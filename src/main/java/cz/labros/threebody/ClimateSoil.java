package cz.labros.threebody;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.block.Block;
import net.minecraft.block.BlockState;
import net.minecraft.block.Blocks;
import net.minecraft.block.SnowyBlock;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;

import java.util.HashSet;
import java.util.List;
import java.util.Set;

/**
 * Rain in STABLE quickly brings grass back: exposed dirt recovers even with no
 * grass nearby. Without rain only vanilla spreading applies. Coarse dirt and former podzol are only restored where the climate changed them,
 * so those positions are saved with the world.
 */
final class ClimateSoil {
    private static final int SHORT_GRASS_ONE_IN = 8;

    private ClimateSoil() {
    }

    static void rememberCoarse(ServerWorld world, BlockPos pos) {
        State state = state(world);
        if (state.coarse.add(pos.asLong())) {
            state.markDirty();
        }
    }

    static void rememberPodzol(ServerWorld world, BlockPos pos) {
        State state = state(world);
        if (state.podzol.add(pos.asLong())) {
            state.markDirty();
        }
    }

    /** Called for sampled surface columns in STABLE. */
    static void recover(ServerWorld world, BlockPos ground, Random random) {
        BlockState soil = world.getBlockState(ground);
        if (!soil.isOf(Blocks.DIRT) && !soil.isOf(Blocks.COARSE_DIRT)) {
            return;
        }
        if (world.hasRain(ground.up())) {
            restore(world, ground.toImmutable(), random);
        }
    }

    /** Turns one block of climate-damaged soil back into grass (or podzol). */
    static void restore(ServerWorld world, BlockPos pos, Random random) {
        BlockState soil = world.getBlockState(pos);
        boolean coarse = soil.isOf(Blocks.COARSE_DIRT);
        if (!coarse && !soil.isOf(Blocks.DIRT)) {
            return;
        }
        BlockPos abovePos = pos.up();
        BlockState above = world.getBlockState(abovePos);
        boolean snow = above.isOf(Blocks.SNOW);
        if (!above.getFluidState().isEmpty() || above.isOpaqueFullCube()) {
            return;
        }
        State state = state(world);
        long key = pos.asLong();
        // Coarse dirt placed by world generation or by players stays.
        if (coarse && !state.coarse.contains(key)) {
            return;
        }
        boolean wasPodzol = state.podzol.contains(key);
        BlockState restored = (wasPodzol ? Blocks.PODZOL : Blocks.GRASS_BLOCK)
                .getDefaultState()
                .with(SnowyBlock.SNOWY, snow || above.isOf(Blocks.SNOW_BLOCK));
        world.setBlockState(pos, restored, Block.NOTIFY_ALL);
        if (state.coarse.remove(key) | state.podzol.remove(key)) {
            state.markDirty();
        }
        if (!wasPodzol && above.isAir() && random.nextInt(SHORT_GRASS_ONE_IN) == 0) {
            world.setBlockState(abovePos, Blocks.SHORT_GRASS.getDefaultState(), Block.NOTIFY_ALL);
        }
    }

    private static State state(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(State.TYPE);
    }

    private static final class State extends PersistentState {
        private static final Codec<State> CODEC = RecordCodecBuilder.create(instance ->
                instance.group(
                        Codec.LONG.listOf().optionalFieldOf("coarse", List.of())
                                .forGetter(state -> List.copyOf(state.coarse)),
                        Codec.LONG.listOf().optionalFieldOf("podzol", List.of())
                                .forGetter(state -> List.copyOf(state.podzol))
                ).apply(instance, State::new));
        private static final PersistentStateType<State> TYPE = new PersistentStateType<>(
                "threebodyworld_soil", State::new, CODEC, null);

        private final Set<Long> coarse = new HashSet<>();
        private final Set<Long> podzol = new HashSet<>();

        private State() {
        }

        private State(List<Long> coarse, List<Long> podzol) {
            this.coarse.addAll(coarse);
            this.podzol.addAll(podzol);
        }
    }
}
