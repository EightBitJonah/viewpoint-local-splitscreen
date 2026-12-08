package jp.viewpointsplit.copy;

import net.bytebuddy.jar.asm.ClassReader;
import net.bytebuddy.jar.asm.ClassVisitor;
import net.bytebuddy.jar.asm.ClassWriter;
import net.bytebuddy.jar.asm.Label;
import net.bytebuddy.jar.asm.MethodVisitor;
import net.bytebuddy.jar.asm.Opcodes;

// What changes in a Viewpoint class when it is loaded as player 2's copy (SecondLoader calls rewrite for every class).
// Viewpoint is written for "the local player is player 0, alone, with the keyboard and mouse"; her copy keeps
// believing that, and each rule below gives it player 2's version of one of those facts:
//   - the players array, the current player, player/listener/reticle/camera indices   -> Swaps
//   - keyboard and mouse state                                                       -> nothing pressed (she is on a pad)
//   - the interaction panel's screen size and draw calls                             -> view.Panel (her part of the screen)
//   - the sound listener slot                                                        -> sound.Sound.listener3D
//   - members of the classes shared with player 1's copy (ShareSets)                 -> SharedAccess, or Packs
//   - Lua functions that exist once per player (LUA_PER_PLAYER)                      -> her "...2" names
//   - whole methods that must run once per game, not once per copy (STUBS)           -> empty
// Rules only ever swap an instruction for one with the same stack effect, so stack map frames stay valid and no
// class hierarchy is needed while rewriting (ClassWriter flags 0).
//
// Every rule has a check in tools/SelfCheck.java that runs offline against a real Viewpoint.jar (lesson L3: a
// harness that only loads classes cannot see a wrong rewrite; the call sites have to be looked at). When adding a
// rule, add its check.
public final class Rewrite {
    private Rewrite() {}

    // Where the rewritten code calls into this mod (internal names). SelfCheck.rewriteTargets verifies each call the
    // rewrite emits against these classes: same name, same descriptor, public static.
    static final String SWAPS = "jp/viewpointsplit/copy/Swaps";
    static final String PACKS = "jp/viewpointsplit/copy/Packs";
    static final String PANEL = "jp/viewpointsplit/view/Panel";
    static final String SOUND = "jp/viewpointsplit/sound/Sound";
    static final String WAIT = "jp/viewpointsplit/view/FirstWait";
    static final String SHARED_ACCESS_CLASS = "jp/viewpointsplit/copy/SharedAccess";

    // Methods whose body player 2's copy replaces with an empty one (return; or return null;), by internal owner and
    // name, all overloads. Viewpoint's addon system (0.1.7): player 1's copy runs it for the whole game. A second one
    // would install every addon hook into the game again, write the same addons.* settings, and plug its own model
    // feed into the shared ModelPacks. AddonHooks.frame, AddonHooks.luaInit and ViewFeed.publish skip a null
    // AddonSystem.current(). tools/ShareSet.java reads this list too.
    // Viewpoint's batched skeleton step (0.1.7, viewpoint.sim.SkeletonPort): updating takes a character's shared
    // AnimationPlayer (updateBones = false), updated gathers its tracks, and FixHooks.objectsAnimated poses the batch.
    // That last call only reaches player 1's copy, so a zombie her copy took was never posed: zombies near player 2
    // glided (2026-11-04). The step works on shared game state, so it runs once, in player 1's copy; zombies it doesn't
    // take keep the game's own animation, as with one player.
    public static final java.util.Set<String> STUBS = java.util.Set.of("viewpoint/AddonHooks.startSystem", "viewpoint/addons/AddonSystem.start",
            "viewpoint/sim/SkeletonPort.updating", "viewpoint/sim/SkeletonPort.updated");

    // Calls to shared members that the rewrite sends to copy.Packs instead (see Rewriter.visitMethodInsn), so player 2's
    // copy gets something of its own: PackModels.settled (each model is handed out once), PackModel.texture (0.1.7: a
    // PackTexture draws through its copy's ModelDraws). tools/ShareSet.java reads this list too.
    public static final java.util.Set<String> REDIRECTED = java.util.Set.of("viewpoint/render/PackModels.settled", "viewpoint/render/PackModel.texture");

    // Lua globals that Viewpoint's Lua builds for player 1 only and that player 2's own Lua copy provides under a name
    // of her own, by the global's name. Every string constant in her copy (an ldc, a bootstrap argument of an
    // invokedynamic, string concatenation recipes included, a field's constant value) that starts with "<name>." is
    // renamed: "ViewpointInventory.open" becomes "ViewpointInventory2.open". The bare name is not: ModLua.load asks
    // LuaManager.env for "ViewpointLoot" to know whether Viewpoint's Lua is loaded at all, and that stays player 1's.
    // Viewpoint's Java calls these through LootActions.call, which looks the function up by that dotted name
    // (LuaManager.getFunctionObject: no throw, an error line and null if a table or function is missing), reports once,
    // and answers null, so a missing copy leaves her screen shut and her loot actions undone instead of driving player 1's.
    // Today: the inventory screen (0.1.7: InventoryScreen opens, closes, polls and tabs it) and the loot actions
    // (ViewpointLoot.select focuses that screen and the pad). SelfCheck pins the calls and fails on any new Lua name
    // Viewpoint's Java calls that has no decision there.
    public static final java.util.Map<String, String> LUA_PER_PLAYER = java.util.Map.of("ViewpointInventory", "ViewpointInventory2",
            "ViewpointLoot", "ViewpointLoot2");

    /** A string constant as player 2's copy should see it (LUA_PER_PLAYER), or the same string. */
    public static String luaName(String s) {
        int dot = s.indexOf('.');
        if (dot <= 0) return s;
        String head = s.substring(0, dot);
        // a concatenation recipe whose first slot comes before the dot: not a name this rule knows
        if (head.indexOf('\u0001') >= 0 || head.indexOf('\u0002') >= 0) return s;
        String mine = LUA_PER_PLAYER.get(head);
        return mine == null ? s : mine + s.substring(dot);
    }

    /** luaName over constants of every kind an ldc or a bootstrap method takes (dynamic constants' own arguments too). */
    static Object luaConstant(Object v) {
        if (v instanceof String s) return luaName(s);
        if (v instanceof net.bytebuddy.jar.asm.ConstantDynamic cd) {
            Object[] args = new Object[cd.getBootstrapMethodArgumentCount()];
            for (int i = 0; i < args.length; i++) args[i] = cd.getBootstrapMethodArgument(i);
            Object[] renamed = luaConstants(args);
            return renamed == args ? cd : new net.bytebuddy.jar.asm.ConstantDynamic(cd.getName(), cd.getDescriptor(), cd.getBootstrapMethod(), renamed);
        }
        return v;
    }

    /** The bootstrap arguments with luaConstant applied, or the same array if none changed. */
    static Object[] luaConstants(Object[] args) {
        Object[] out = args;
        for (int i = 0; i < args.length; i++) {
            Object v = luaConstant(args[i]);
            if (v == args[i]) continue; // same instance: unchanged (luaName returns the same string when it renames nothing)
            if (out == args) out = args.clone();
            out[i] = v;
        }
        return out;
    }

    static final net.bytebuddy.jar.asm.Handle SHARED_ACCESS = new net.bytebuddy.jar.asm.Handle(Opcodes.H_INVOKESTATIC,
            SHARED_ACCESS_CLASS, "bootstrap",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;ILjava/lang/String;)Ljava/lang/invoke/CallSite;",
            false);

    static final net.bytebuddy.jar.asm.Handle SHARED_ERASED = new net.bytebuddy.jar.asm.Handle(Opcodes.H_INVOKESTATIC,
            SHARED_ACCESS_CLASS, "erased",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;ILjava/lang/String;Ljava/lang/String;)Ljava/lang/invoke/CallSite;",
            false);

    static final net.bytebuddy.jar.asm.Handle SHARED_LAMBDA = new net.bytebuddy.jar.asm.Handle(Opcodes.H_INVOKESTATIC,
            SHARED_ACCESS_CLASS, "lambda",
            "(Ljava/lang/invoke/MethodHandles$Lookup;Ljava/lang/String;Ljava/lang/invoke/MethodType;Ljava/lang/invoke/MethodType;"
                    + "ILjava/lang/String;Ljava/lang/String;Ljava/lang/String;Ljava/lang/invoke/MethodType;)Ljava/lang/invoke/CallSite;",
            false);

    // The interaction panel's drawing in player 2's copy goes into her part of the screen (Rewriter, panel): LootPanel
    // itself and the classes it draws with (PanelShapes since 0.1.7-rc4: the rounded frame, the chosen row, the key caps;
    // PanelRows and MenuStyle since 0.1.7 final: the rows' icons and all the panel's text). A drawing class missing here
    // draws her panel's pieces in player 1's part. SelfCheck.panelDraws finds any, and any draw call in these classes
    // that panelDraw has no answer for.
    static final java.util.Set<String> PANEL_CLASSES = java.util.Set.of("viewpoint/interact/PanelShapes", "viewpoint/interact/PanelRows",
            "viewpoint/interact/MenuStyle");

    public static boolean panelClass(String owner) {
        return owner.startsWith("viewpoint/interact/LootPanel") || PANEL_CLASSES.contains(owner);
    }

    /** For a draw call in a panel class: the descriptor of the view.Panel method (renderi2 / drawString2) that takes its place, or null. */
    public static String panelDraw(String owner, String name, String desc) {
        if (owner.equals("zombie/core/SpriteRenderer") && name.equals("renderi")
                && desc.equals("(Lzombie/core/textures/Texture;IIIIFFFFLjava/util/function/Consumer;)V"))
            return "(Lzombie/core/SpriteRenderer;Lzombie/core/textures/Texture;IIIIFFFFLjava/util/function/Consumer;)V";
        if (owner.equals("zombie/ui/TextManager") && name.equals("DrawString")) {
            if (desc.equals("(Lzombie/ui/UIFont;DDLjava/lang/String;DDDD)V")) return "(Lzombie/ui/TextManager;Lzombie/ui/UIFont;DDLjava/lang/String;DDDD)V";
            if (desc.equals("(Lzombie/ui/UIFont;DDDLjava/lang/String;DDDD)V")) return "(Lzombie/ui/TextManager;Lzombie/ui/UIFont;DDDLjava/lang/String;DDDD)V";
        }
        return null;
    }

    public static byte[] rewrite(byte[] in) { return rewrite(in, null); }

    public static byte[] rewrite(byte[] in, SecondLoader loader) {
        ClassReader r = new ClassReader(in);
        ClassWriter w = new ClassWriter(r, 0); // only same-size-stack swaps below, so no frame recomputation needed
        r.accept(new ClassVisitor(Opcodes.ASM9, w) {
            String owner;
            @Override public void visit(int v, int a, String n, String s, String sup, String[] i) { owner = n; super.visit(v, a, n, s, sup, i); }
            @Override public net.bytebuddy.jar.asm.FieldVisitor visitField(int a, String n, String d, String s, Object value) {
                return super.visitField(a, n, d, s, value instanceof String str ? luaName(str) : value);
            }
            @Override public MethodVisitor visitMethod(int a, String n, String d, String s, String[] e) {
                MethodVisitor mv = super.visitMethod(a, n, d, s, e);
                if (STUBS.contains(owner + "." + n) && (a & Opcodes.ACC_ABSTRACT) == 0) { // also without a loader, so SelfCheck verifies the stubs
                    net.bytebuddy.jar.asm.Type ret = net.bytebuddy.jar.asm.Type.getReturnType(d);
                    mv.visitCode();
                    if (ret.getSort() == net.bytebuddy.jar.asm.Type.VOID) mv.visitInsn(Opcodes.RETURN);
                    else if (ret.getSort() == net.bytebuddy.jar.asm.Type.OBJECT || ret.getSort() == net.bytebuddy.jar.asm.Type.ARRAY) { mv.visitInsn(Opcodes.ACONST_NULL); mv.visitInsn(Opcodes.ARETURN); }
                    else throw new IllegalStateException("stub for a primitive result: " + owner + "." + n + d);
                    int locals = (net.bytebuddy.jar.asm.Type.getArgumentsAndReturnSizes(d) >> 2) - ((a & Opcodes.ACC_STATIC) != 0 ? 1 : 0);
                    mv.visitMaxs(1, locals);
                    mv.visitEnd();
                    return null; // the original body is not copied
                }
                boolean gate = owner.equals("viewpoint/FP") && n.equals("renderWorld");
                return new Rewriter(mv, gate, panelClass(owner), loader, owner);
            }
        }, 0);
        return w.toByteArray();
    }

    static final class Rewriter extends MethodVisitor {
        private boolean gatePending; // FP.renderWorld: "if (playerIndex != 0) return false" becomes "!= 1"
        private boolean lastWasLoad1;
        private final boolean panel; // LootPanel: full screen means player 2's part of it
        private final SecondLoader loader; // null: nothing shared (SelfCheck)
        private final String cls; // internal name of the class being rewritten (view.FirstWait's redirects are per class)

        Rewriter(MethodVisitor mv, boolean gate, boolean panel, SecondLoader loader, String cls) {
            super(Opcodes.ASM9, mv);
            gatePending = gate;
            this.panel = panel;
            this.loader = loader;
            this.cls = cls;
        }

        /** A shared class's package-private member, through SharedAccess (bound once, then a plain call). */
        private boolean shared(int op, String owner, String name, String desc) {
            if (loader == null || !loader.hidden(op, owner, name, desc)) return false;
            String type = switch (op) {
                case Opcodes.GETSTATIC -> "()" + desc;
                case Opcodes.PUTSTATIC -> "(" + desc + ")V";
                case Opcodes.GETFIELD -> "(L" + owner + ";)" + desc;
                case Opcodes.PUTFIELD -> "(L" + owner + ";" + desc + ")V";
                case Opcodes.INVOKESTATIC -> desc;
                default -> "(L" + owner + ";" + desc.substring(1); // invokevirtual/invokeinterface: the receiver first
            };
            String site = loader.erased(type);
            if (site.equals(type)) super.visitInvokeDynamicInsn(name, type, SHARED_ACCESS, op, owner.replace('/', '.'));
            else super.visitInvokeDynamicInsn(name, site, SHARED_ERASED, op, owner.replace('/', '.'), type);
            return true;
        }

        @Override public void visitVarInsn(int op, int var) {
            lastWasLoad1 = op == Opcodes.ILOAD && var == 1;
            super.visitVarInsn(op, var);
        }

        @Override public void visitJumpInsn(int op, Label l) {
            if (gatePending && lastWasLoad1 && op == Opcodes.IFEQ) {
                gatePending = false;
                super.visitInsn(Opcodes.ICONST_1);
                super.visitJumpInsn(Opcodes.IF_ICMPEQ, l);
            } else {
                super.visitJumpInsn(op, l);
            }
            lastWasLoad1 = false;
        }

        @Override public void visitFieldInsn(int op, String owner, String name, String desc) {
            lastWasLoad1 = false;
            if (shared(op, owner, name, desc)) return;
            if (op == Opcodes.GETSTATIC && owner.equals("zombie/characters/IsoPlayer") && name.equals("players")) {
                super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "players2", "()[Lzombie/characters/IsoPlayer;", false);
                return;
            }
            // The Vulkan device count: one for both copies, since both create and destroy the one shared LWJGL VK
            // (Swaps.vkLoadersGet/Set).
            if (owner.equals("viewpoint/upscale/VulkanDevice") && name.equals("onLoader") && desc.equals("I")) {
                if (op == Opcodes.GETSTATIC) { super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "vkLoadersGet", "()I", false); return; }
                if (op == Opcodes.PUTSTATIC) { super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "vkLoadersSet", "(I)V", false); return; }
            }
            // A sound listener's index is a player index: the second copy's player 0 is player 2.
            if (op == Opcodes.GETFIELD && owner.equals("fmod/fmod/SoundListener") && name.equals("index")) {
                super.visitFieldInsn(op, owner, name, desc);
                super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "swapIndex", "(I)I", false);
                return;
            }
            // Player 2 plays on a controller: the second copy never sees keyboard or mouse state.
            if (owner.equals("zombie/input/Mouse") || owner.equals("zombie/input/GameKeyboard")) {
                if (op == Opcodes.GETSTATIC && desc.equals("[Z")) { super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "noButtons", "()[Z", false); return; }
                if (op == Opcodes.GETSTATIC && (desc.equals("I") || desc.equals("Z"))) { super.visitInsn(Opcodes.ICONST_0); return; }
                if (op == Opcodes.PUTSTATIC && (desc.equals("I") || desc.equals("Z"))) { super.visitInsn(Opcodes.POP); return; }
            }
            super.visitFieldInsn(op, owner, name, desc);
        }

        @Override public void visitMethodInsn(int op, String owner, String name, String desc, boolean itf) {
            lastWasLoad1 = false;
            // PackModels.settled hands each settled model out once: player 2's copy takes its own copies (Packs.settled2).
            if (loader != null && loader.sharesPacks() && op == Opcodes.INVOKESTATIC && owner.equals("viewpoint/render/PackModels")
                    && name.equals("settled") && desc.equals("()Lviewpoint/render/PackModel;")) {
                super.visitMethodInsn(op, PACKS, "settled2", "()Ljava/lang/Object;", false);
                super.visitTypeInsn(Opcodes.CHECKCAST, "viewpoint/render/PackModel");
                return;
            }
            // PackModel.texture() (0.1.7) gives player 1's copy's PackTexture, which draws through that copy's
            // ModelMeshes and ModelDraws: player 2's copy takes one of its own class (Packs.texture2).
            if (loader != null && loader.sharesPacks() && op == Opcodes.INVOKEVIRTUAL && owner.equals("viewpoint/render/PackModel")
                    && name.equals("texture") && desc.equals("()Lviewpoint/render/PackTexture;")) {
                super.visitMethodInsn(Opcodes.INVOKESTATIC, PACKS, "texture2", "(Ljava/lang/Object;)Ljava/lang/Object;", false);
                super.visitTypeInsn(Opcodes.CHECKCAST, "viewpoint/render/PackTexture");
                return;
            }
            if ((op == Opcodes.INVOKESTATIC || op == Opcodes.INVOKEVIRTUAL || op == Opcodes.INVOKEINTERFACE)
                    && shared(op, owner, name, desc)) return;
            if (panel && op == Opcodes.INVOKEVIRTUAL) {
                if (owner.equals("zombie/core/Core") && (name.equals("getScreenWidth") || name.equals("getScreenHeight")) && desc.equals("()I")) {
                    super.visitInsn(Opcodes.POP); // the Core instance
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, PANEL, name.equals("getScreenWidth") ? "screenW2" : "screenH2", "()I", false);
                    return;
                }
                String draw = panelDraw(owner, name, desc);
                if (draw != null) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, PANEL, name.equals("renderi") ? "renderi2" : "drawString2", draw, false);
                    return;
                }
            }
            if (op == Opcodes.INVOKESTATIC) {
                // Player 2's first switch into first person (view.FirstWait has the whole story). Her prepare gate
                // follows player 1's copy, so her renderer prepares in the background; a switch asked before it is
                // ready waits in FirstWait instead of starting the renderer in one blocking call. ViewSwitch's own
                // call (after its wait) is left alone: her copy never takes that wait.
                if (owner.equals("viewpoint/platform/Onboarding") && name.equals("mayPrepare") && desc.equals("()Z")) {
                    super.visitMethodInsn(op, WAIT, "mayPrepare2", desc, false);
                    return;
                }
                if (owner.equals("viewpoint/ViewSwitch") && name.equals("toggle") && desc.equals("(Lzombie/characters/IsoGameCharacter;Z)V")
                        && !cls.equals("viewpoint/ViewSwitch")) {
                    super.visitMethodInsn(op, WAIT, "toggle2", desc, false);
                    return;
                }
                // (Until 2026-12-05 IsoUpkeep's Warmup.rendererReady() was forced false here, to save GPU memory. That made
                // FP.switchView throw her whole first-person world away on every isometric -> first-person switch, a
                // stall on slow machines (Yashiro: "switching between the two is still no good"). Removed: her copy now
                // keeps its world built while she plays isometric, as player 1's does. REBUILD.md 21.)
                if (owner.equals("zombie/characters/IsoPlayer") && name.equals("getInstance") && desc.equals("()Lzombie/characters/IsoPlayer;")) {
                    super.visitMethodInsn(op, SWAPS, "instance2", desc, false);
                    return;
                }
                if (owner.equals("fmod/javafmod") && name.equals("FMOD_Studio_Listener3D")) {
                    super.visitMethodInsn(op, SOUND, "listener3D", desc, false); // player 2's listener slot, not 0
                    return;
                }
                if (owner.equals("viewpoint/core/SplitScreen") && name.equals("count")) {
                    super.visitMethodInsn(op, SWAPS, "one", desc, false);
                    return;
                }
                // A camera's player index: the second copy's player 0 is player 2. Controls.reticle turns its aim point
                // into reticle pixels with IsoCamera.getOffX/getOffY(0); the game turns them back into the world with
                // player 2's camera (IsoPlayer.calculateAimVector, AimingReticle.getX(1)). With player 1's camera
                // offset, player 2's aim was off by the distance between the two players and, once they were apart,
                // turned her body away from player 1 in third person.
                if (owner.equals("zombie/iso/IsoCamera") && (name.equals("getOffX") || name.equals("getOffY")) && desc.equals("(I)F")) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "swapIndex", "(I)I", false);
                    super.visitMethodInsn(op, owner, name, desc, itf);
                    return;
                }
                // A reticle's player index too: CombatHooks.skipIsoReticle asks "reticle == IsoReticle.getInstance(0)"
                // to know its own player's reticle. Unswapped, player 2's copy took her reticle for someone else's,
                // Controls.skipReticle left it uncentred and hid it: no crosshair at all while she aimed a gun.
                if (owner.equals("zombie/iso/sprite/IsoReticle") && name.equals("getInstance") && desc.equals("(I)Lzombie/iso/sprite/IsoReticle;")) {
                    super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "swapIndex", "(I)I", false);
                    super.visitMethodInsn(op, owner, name, desc, itf);
                    return;
                }
                boolean input = owner.equals("zombie/input/GameKeyboard") || owner.equals("zombie/input/Mouse")
                        || owner.equals("org/lwjglx/input/Keyboard") || owner.equals("org/lwjglx/input/Mouse");
                if (input && desc.equals("(I)Z")) { super.visitInsn(Opcodes.POP); super.visitInsn(Opcodes.ICONST_0); return; }
                if (input && desc.equals("(I)V")) { super.visitInsn(Opcodes.POP); return; }
                if (input && desc.equals("()I")) { super.visitInsn(Opcodes.ICONST_0); return; }
            }
            // ...and its zoom (Core.getZoom(0) in Controls.reticle), which AimingReticle.getX(1) multiplies back by
            // player 2's.
            if (op == Opcodes.INVOKEVIRTUAL && owner.equals("zombie/core/Core") && name.equals("getZoom") && desc.equals("(I)F")) {
                super.visitMethodInsn(Opcodes.INVOKESTATIC, SWAPS, "swapIndex", "(I)I", false);
                super.visitMethodInsn(op, owner, name, desc, itf);
                return;
            }
            super.visitMethodInsn(op, owner, name, desc, itf);
        }

        /**
         * A method reference or lambda (LambdaMetafactory) whose implementation is a shared class's package-private
         * method: the metafactory checks access from player 2's class, so SharedAccess.lambda builds the object instead.
         */
        @Override public void visitInvokeDynamicInsn(String name, String desc, net.bytebuddy.jar.asm.Handle bsm, Object... args) {
            lastWasLoad1 = false;
            args = luaConstants(args); // Lua names in bootstrap arguments too: string concatenation recipes and constants (L3)
            if (loader != null && bsm.getOwner().equals("java/lang/invoke/LambdaMetafactory") && bsm.getName().equals("metafactory")
                    && args.length == 3 && args[1] instanceof net.bytebuddy.jar.asm.Handle impl) {
                int op = switch (impl.getTag()) {
                    case Opcodes.H_INVOKESTATIC -> Opcodes.INVOKESTATIC;
                    case Opcodes.H_INVOKEVIRTUAL -> Opcodes.INVOKEVIRTUAL;
                    case Opcodes.H_INVOKEINTERFACE -> Opcodes.INVOKEINTERFACE;
                    default -> -1;
                };
                String iface = net.bytebuddy.jar.asm.Type.getReturnType(desc).getInternalName();
                if (op > 0 && loader.hidden(op, impl.getOwner(), impl.getName(), impl.getDesc()) && loader.publicInterface(iface)) {
                    super.visitInvokeDynamicInsn(name, desc, SHARED_LAMBDA, args[0], impl.getTag(), impl.getOwner().replace('/', '.'),
                            impl.getName(), impl.getDesc(), args[2]);
                    return;
                }
            }
            super.visitInvokeDynamicInsn(name, desc, bsm, args);
        }

        @Override public void visitInsn(int op) { lastWasLoad1 = false; super.visitInsn(op); }
        @Override public void visitIntInsn(int op, int operand) { lastWasLoad1 = false; super.visitIntInsn(op, operand); }
        @Override public void visitTypeInsn(int op, String type) { lastWasLoad1 = false; super.visitTypeInsn(op, type); }
        @Override public void visitLdcInsn(Object v) { lastWasLoad1 = false; super.visitLdcInsn(luaConstant(v)); }
    }
}
