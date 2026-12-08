import java.io.InputStream;
import java.io.OutputStream;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.Enumeration;
import java.util.zip.ZipEntry;
import java.util.zip.ZipFile;
import java.util.zip.ZipOutputStream;

import org.objectweb.asm.ClassReader;
import org.objectweb.asm.ClassWriter;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.*;

/**
 * Makes ae2wtlib's Restock ignore right-clicks on Crazy AE2 Addons research pedestals.
 *
 * Adds this to the start of AE2wtlibForge.handle(PlayerInteractEvent.RightClickBlock):
 *
 *   if ("crazyae2addons:research_pedestal_top".equals(String.valueOf(ForgeRegistries.BLOCKS.getKey(
 *           event.getLevel().getBlockState(event.getPos()).getBlock())))) return;
 *
 * Usage: java -cp asm.jar;asm-tree.jar RestockPedestalPatch.java stock.jar patched.jar
 */
public class RestockPedestalPatch {
    static final String CLASS = "de/mari_023/ae2wtlib/AE2wtlibForge.class";
    static final String EVENT = "net/minecraftforge/event/entity/player/PlayerInteractEvent$RightClickBlock";

    public static void main(String[] args) throws Exception {
        try (ZipFile in = new ZipFile(args[0]);
             ZipOutputStream out = new ZipOutputStream(Files.newOutputStream(Path.of(args[1])))) {
            boolean patched = false;
            for (Enumeration<? extends ZipEntry> e = in.entries(); e.hasMoreElements(); ) {
                ZipEntry entry = e.nextElement();
                byte[] data;
                try (InputStream s = in.getInputStream(entry)) {
                    data = s.readAllBytes();
                }
                if (entry.getName().equals(CLASS)) {
                    data = patch(data);
                    patched = true;
                }
                ZipEntry copy = new ZipEntry(entry.getName());
                copy.setTime(entry.getTime());
                out.putNextEntry(copy);
                out.write(data);
                out.closeEntry();
            }
            if (!patched) throw new IllegalStateException("class not found: " + CLASS);
        }
    }

    static byte[] patch(byte[] data) {
        ClassNode node = new ClassNode();
        new ClassReader(data).accept(node, 0);
        MethodNode method = node.methods.stream()
                .filter(m -> m.name.equals("handle") && m.desc.equals("(L" + EVENT + ";)V"))
                .findFirst().orElseThrow();

        LabelNode carryOn = new LabelNode();
        InsnList add = new InsnList();
        add.add(new LdcInsnNode("crazyae2addons:research_pedestal_top"));
        add.add(new FieldInsnNode(Opcodes.GETSTATIC, "net/minecraftforge/registries/ForgeRegistries",
                "BLOCKS", "Lnet/minecraftforge/registries/IForgeRegistry;"));
        add.add(new VarInsnNode(Opcodes.ALOAD, 0));
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, EVENT, "getLevel",
                "()Lnet/minecraft/world/level/Level;"));
        add.add(new VarInsnNode(Opcodes.ALOAD, 0));
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, EVENT, "getPos",
                "()Lnet/minecraft/core/BlockPos;"));
        // m_8055_ = Level.getBlockState, m_60734_ = BlockState.getBlock (runtime names)
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/Level", "m_8055_",
                "(Lnet/minecraft/core/BlockPos;)Lnet/minecraft/world/level/block/state/BlockState;"));
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "net/minecraft/world/level/block/state/BlockState",
                "m_60734_", "()Lnet/minecraft/world/level/block/Block;"));
        add.add(new MethodInsnNode(Opcodes.INVOKEINTERFACE, "net/minecraftforge/registries/IForgeRegistry",
                "getKey", "(Ljava/lang/Object;)Lnet/minecraft/resources/ResourceLocation;", true));
        add.add(new MethodInsnNode(Opcodes.INVOKESTATIC, "java/lang/String", "valueOf",
                "(Ljava/lang/Object;)Ljava/lang/String;"));
        add.add(new MethodInsnNode(Opcodes.INVOKEVIRTUAL, "java/lang/String", "equals",
                "(Ljava/lang/Object;)Z"));
        add.add(new JumpInsnNode(Opcodes.IFEQ, carryOn));
        add.add(new InsnNode(Opcodes.RETURN));
        add.add(carryOn);
        add.add(new FrameNode(Opcodes.F_SAME, 0, null, 0, null));
        method.instructions.insert(add);

        ClassWriter writer = new ClassWriter(ClassWriter.COMPUTE_MAXS);
        node.accept(writer);
        return writer.toByteArray();
    }
}
