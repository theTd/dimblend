package dimblend.experience.ignition;

import org.junit.jupiter.api.Test;
import org.objectweb.asm.ClassReader;
import org.objectweb.asm.Opcodes;
import org.objectweb.asm.tree.ClassNode;
import org.objectweb.asm.tree.FieldInsnNode;
import org.objectweb.asm.tree.IntInsnNode;
import org.objectweb.asm.tree.MethodInsnNode;

import java.io.IOException;
import java.util.ArrayList;
import java.util.List;

import static org.junit.jupiter.api.Assertions.*;

class OilBarrelCapacityTest {
    @Test
    void oilBarrelStillUsesCreatesConfiguredBucketsPerBlock() throws IOException {
        // Inspect both packaged methods without initializing the mods or their server configs.
        var barrel = capacityInstructions("com/jesz/createdieselgenerators/content/oil_barrel/OilBarrelBlockEntity");
        var tank = capacityInstructions("com/simibubi/create/content/fluids/tank/FluidTankBlockEntity");
        assertEquals(tank, barrel);
        assertTrue(barrel.contains("field com/simibubi/create/infrastructure/config/CFluids.fluidTankCapacity"));
        assertEquals(List.of("int 1000", "opcode " + Opcodes.IMUL, "opcode " + Opcodes.IRETURN),
                barrel.subList(barrel.size() - 3, barrel.size()));
    }

    @Test
    void oilBarrelDeclaresNoPrimingOrExplosion() throws IOException {
        var barrel = readBytecode("com/jesz/createdieselgenerators/content/oil_barrel/OilBarrelBlock");
        for (var method : barrel.methods) {
            assertFalse(List.of("onCaughtFire", "onBlockExploded", "wasExploded").contains(method.name), method.name);
            for (var instruction : method.instructions) {
                if (instruction instanceof MethodInsnNode call) {
                    assertFalse(call.name.equals("explode"), method.name);
                }
            }
        }
    }

    private static ClassNode readBytecode(String owner) throws IOException {
        try (var input = OilBarrelCapacityTest.class.getClassLoader().getResourceAsStream(owner + ".class")) {
            assertNotNull(input, owner);
            var bytecode = new ClassNode();
            new ClassReader(input).accept(bytecode, ClassReader.SKIP_DEBUG | ClassReader.SKIP_FRAMES);
            return bytecode;
        }
    }

    private static List<String> capacityInstructions(String owner) throws IOException {
        var method = readBytecode(owner).methods.stream()
                .filter(candidate -> candidate.name.equals("getCapacityMultiplier") && candidate.desc.equals("()I"))
                .findFirst().orElseThrow();
        List<String> instructions = new ArrayList<>();
        for (var instruction : method.instructions) {
            switch (instruction) {
                case FieldInsnNode field -> instructions.add("field " + field.owner + "." + field.name);
                case MethodInsnNode call -> instructions.add("call " + call.owner + "." + call.name + call.desc);
                case IntInsnNode integer -> instructions.add("int " + integer.operand);
                default -> {
                    if (instruction.getOpcode() >= 0) {
                        instructions.add("opcode " + instruction.getOpcode());
                    }
                }
            }
        }
        return instructions;
    }
}
