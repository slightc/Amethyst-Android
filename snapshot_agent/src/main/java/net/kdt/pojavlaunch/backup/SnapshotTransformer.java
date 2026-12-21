package net.kdt.pojavlaunch.backup;

import java.lang.instrument.ClassFileTransformer;
import java.security.ProtectionDomain;
import org.objectweb.asm.*;
import org.objectweb.asm.tree.*;

import static org.objectweb.asm.Opcodes.*;

/** Recognize the backup operation by its JDK calls, not mappings or version IDs.
 * Leave the complete vanilla method in place as a fallback. */
public final class SnapshotTransformer implements ClassFileTransformer {
    private static final String PATH = "()Ljava/nio/file/Path;";

    @Override public byte[] transform(ClassLoader loader, String name, Class<?> redef,
                                      ProtectionDomain domain, byte[] bytes) {
        if (name == null || (name.contains("/") && !name.startsWith("net/minecraft/")))
            return null;
        try {
            ClassReader reader = new ClassReader(bytes);
            if (!hasZip(reader)) return null;
            ClassNode c = new ClassNode();
            reader.accept(c, ClassReader.EXPAND_FRAMES);
            for (MethodNode m : c.methods) {
                if ((m.access & ACC_STATIC) != 0 || !patch(c.name, m)) continue;
                ClassWriter writer = new ClassWriter(reader, ClassWriter.COMPUTE_MAXS);
                c.accept(writer);
                System.out.println("[Amethyst] Incremental backups enabled for " + name + "." + m.name);
                return writer.toByteArray();
            }
        } catch (RuntimeException | LinkageError e) {
            System.err.println("[Amethyst] Retaining ZIP backup: " + e);
        }
        return null;
    }

    private static boolean hasZip(ClassReader reader) {
        char[] buf = new char[reader.getMaxStringLength()];
        for (int i = 1; i < reader.getItemCount(); i++) {
            int pos = reader.getItem(i);
            if (pos > 0 && reader.readByte(pos - 1) == 7
                    && "java/util/zip/ZipOutputStream".equals(reader.readUTF8(pos, buf))) return true;
        }
        return false;
    }

    private static AbstractInsnNode next(AbstractInsnNode node) {
        do { node = node.getNext(); } while (node != null && node.getOpcode() < 0);
        return node;
    }

    private static boolean self(AbstractInsnNode n) {
        return n instanceof VarInsnNode && n.getOpcode() == ALOAD && ((VarInsnNode)n).var == 0;
    }

    private static boolean patch(String owner, MethodNode m) {
        boolean legacy = "(Ljava/lang/String;)J".equals(m.desc);
        if (!legacy && !"()J".equals(m.desc)) return false;
        AbstractInsnNode start = m.instructions.getFirst();
        while (start != null && start.getOpcode() < 0) start = start.getNext();
        if (!self(start)) return false;
        AbstractInsnNode anchor = next(start);
        if (legacy) {
            // Older storage sources resolve the world ID into local 2 before creating the ZIP.
            if (!(anchor instanceof VarInsnNode) || anchor.getOpcode() != ALOAD || ((VarInsnNode)anchor).var != 1)
                return false;
            anchor = next(anchor);
            if (!(anchor instanceof MethodInsnNode) || !owner.equals(((MethodInsnNode)anchor).owner)
                    || !"(Ljava/lang/String;)Ljava/nio/file/Path;".equals(((MethodInsnNode)anchor).desc)) return false;
            anchor = next(anchor);
            if (!(anchor instanceof VarInsnNode) || anchor.getOpcode() != ASTORE || ((VarInsnNode)anchor).var != 2)
                return false;
        } else {
            if (!(anchor instanceof MethodInsnNode)) return false;
            MethodInsnNode check = (MethodInsnNode)anchor;
            if (!check.owner.equals(owner) || !check.desc.equals("()V") || check.getOpcode() == INVOKESTATIC) return false;
        }
        boolean extension = false, zip = false, walk = false, size = false;
        InsnList source = null;
        for (AbstractInsnNode n : m.instructions) {
            if (n instanceof LdcInsnNode && ".zip".equals(((LdcInsnNode)n).cst)) extension = true;
            if (n.getOpcode() == NEW && "java/util/zip/ZipOutputStream".equals(((TypeInsnNode)n).desc)) zip = true;
            if (n instanceof MethodInsnNode) {
                MethodInsnNode call = (MethodInsnNode)n;
                if (call.owner.equals("java/nio/file/Files") && call.name.equals("walkFileTree")) walk = true;
                if (call.owner.equals("java/nio/file/Files") && call.name.equals("size")) size = true;
            }
            if (legacy) {
                if (zip && !walk && n instanceof VarInsnNode && n.getOpcode() == ALOAD && ((VarInsnNode)n).var == 2
                        && next(n) instanceof TypeInsnNode && next(n).getOpcode() == NEW
                        && ((TypeInsnNode)next(n)).desc.startsWith(owner + "$")) {
                    source = new InsnList();
                    source.add(n.clone(null));
                }
                continue;
            }
            if (!zip || walk || !self(n) || !(next(n) instanceof FieldInsnNode)) continue;
            FieldInsnNode field = (FieldInsnNode)next(n);
            if (field.getOpcode() != GETFIELD || !field.owner.equals(owner)) continue;
            AbstractInsnNode getter = next(field);
            boolean direct = "Ljava/nio/file/Path;".equals(field.desc);
            if (!direct && (!(getter instanceof MethodInsnNode) || !PATH.equals(((MethodInsnNode)getter).desc)
                    || getter.getOpcode() != INVOKEVIRTUAL)) continue;
            AbstractInsnNode visitor = direct ? getter : next(getter);
            if (visitor == null || visitor.getOpcode() != NEW || !((TypeInsnNode)visitor).desc.startsWith(owner + "$"))
                continue;
            if (source != null) return false;
            source = new InsnList();
            source.add(n.clone(null));
            source.add(field.clone(null));
            if (!direct) source.add(getter.clone(null));
        }
        if (!extension || !zip || !walk || !size || source == null) return false;
        LabelNode fallback = new LabelNode();
        source.add(new MethodInsnNode(INVOKESTATIC, "net/kdt/pojavlaunch/backup/SnapshotBridge",
                "create", "(Ljava/nio/file/Path;)J", false));
        source.add(new InsnNode(DUP2));
        source.add(new InsnNode(LCONST_0));
        source.add(new InsnNode(LCMP));
        source.add(new JumpInsnNode(IFLT, fallback));
        source.add(new InsnNode(LRETURN));
        source.add(fallback);
        Object[] locals = legacy ? new Object[]{owner, "java/lang/String", "java/nio/file/Path"} : new Object[]{owner};
        source.add(new FrameNode(F_NEW, locals.length, locals, 1, new Object[]{LONG}));
        source.add(new InsnNode(POP2));
        m.instructions.insert(anchor, source);
        return true;
    }
}
