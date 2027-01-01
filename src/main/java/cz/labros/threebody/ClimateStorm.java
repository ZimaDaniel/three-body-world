package cz.labros.threebody;

import com.mojang.serialization.Codec;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.server.world.ServerWorld;
import net.minecraft.world.PersistentState;
import net.minecraft.world.PersistentStateType;

/**
 * Remembers that FIRESTORM raged since the last STABLE era, so a storm has to
 * follow. Saved in its own file: worlds without it load as "no storm due".
 */
final class ClimateStorm {
    private ClimateStorm() {
    }

    static boolean isDue(ServerWorld world) {
        return state(world).due;
    }

    static void setDue(ServerWorld world, boolean due) {
        State state = state(world);
        if (state.due != due) {
            state.due = due;
            state.markDirty();
        }
    }

    private static State state(ServerWorld world) {
        return world.getPersistentStateManager().getOrCreate(State.TYPE);
    }

    private static final class State extends PersistentState {
        private static final Codec<State> CODEC = RecordCodecBuilder.create(instance ->
                instance.group(
                        Codec.BOOL.optionalFieldOf("due", false)
                                .forGetter(state -> state.due)
                ).apply(instance, State::new));
        private static final PersistentStateType<State> TYPE = new PersistentStateType<>(
                "threebodyworld_storm", State::new, CODEC, null);

        private boolean due;

        private State() {
        }

        private State(boolean due) {
            this.due = due;
        }
    }
}
