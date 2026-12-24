package net.kdt.pojavlaunch.backup;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;
import static org.objectweb.asm.Opcodes.*;

/** Match named (26.x) or Fabric intermediary (1.20/1.21) classes after mod transformations. */
public final class ChunkTransformer implements ClassFileTransformer {
    private static final String BRIDGE = "net/kdt/pojavlaunch/backup/ChunkMetrics";
    private static final String BUILDER = "/client/render/chunk/compile/executor/ChunkBuilder";

    private static MethodInsnNode call(String method, String desc) {
        return new MethodInsnNode(INVOKESTATIC, BRIDGE, method, desc, false);
    }

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> type,
                                      ProtectionDomain domain, byte[] bytes) {
        if (name == null) return null;
        boolean sodium = name.equals("net/caffeinemc/mods/sodium" + BUILDER)
                || name.equals("me/jellysquid/mods/sodium" + BUILDER);
        boolean renderer = sodium || name.equals("net/minecraft/client/renderer/chunk/SectionRenderDispatcher")
                || name.equals("net/minecraft/class_846");
        boolean tick = name.equals("net/minecraft/server/MinecraftServer");
        boolean generation = name.equals("net/minecraft/world/level/chunk/ChunkGenerator")
                || name.equals("net/minecraft/class_2794");
        boolean load = name.equals("net/minecraft/client/multiplayer/ClientChunkCache")
                || name.equals("net/minecraft/class_631");
        if (!(renderer || tick || generation || load)) return null;
        try {
            ClassReader reader = new ClassReader(bytes);
            ClassNode node = new ClassNode();
            reader.accept(node, 0);
            boolean changed = false;
            for (MethodNode m : node.methods) {
                if ((m.access & (ACC_STATIC | ACC_ABSTRACT | ACC_NATIVE)) != 0) continue;
                if (renderer && !m.name.equals("<init>")) continue;
                if (tick && (!(m.name.equals("tickServer") || m.name.equals("method_3748"))
                        || !m.desc.equals("(Ljava/util/function/BooleanSupplier;)V"))) continue;
                if (generation && (!(m.name.equals("applyBiomeDecoration") || m.name.equals("method_12102"))
                        || !m.desc.endsWith(")V") || Type.getArgumentTypes(m.desc).length != 3)) continue;
                if (load && (!(m.name.equals("replaceWithPacketData") || m.name.equals("method_16020"))
                        || !m.desc.startsWith("(II") || Type.getReturnType(m.desc).getSort() != Type.OBJECT)) continue;
                if (tick) m.instructions.insert(call("beginTick", "()V"));
                for (AbstractInsnNode n : m.instructions.toArray()) {
                    if (n.getOpcode() != (load ? ARETURN : RETURN)) continue;
                    InsnList hook = new InsnList();
                    if (renderer) {
                        hook.add(new VarInsnNode(ALOAD, 0));
                        hook.add(new InsnNode(sodium ? ICONST_1 : ICONST_0));
                        hook.add(call("renderer", "(Ljava/lang/Object;Z)V"));
                    } else if (load) {
                        hook.add(new InsnNode(DUP));
                        hook.add(call("loaded", "(Ljava/lang/Object;)V"));
                    } else {
                        hook.add(call(tick ? "endTick" : "generated", "()V"));
                    }
                    m.instructions.insertBefore(n, hook);
                    changed = true;
                }
            }
            if (!changed) return null;
            ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
            node.accept(writer);
            byte[] result = writer.toByteArray();
            if (generation || load) ChunkMetrics.available(generation);
            System.out.println("[Amethyst] Chunk HUD: " + name);
            return result;
        } catch (RuntimeException | LinkageError unavailable) {
            System.err.println("[Amethyst] Skipping chunk metric " + name + ": " + unavailable);
            return null;
        }
    }
}
