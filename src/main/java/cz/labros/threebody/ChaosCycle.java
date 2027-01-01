package cz.labros.threebody;

import net.minecraft.util.math.random.Random;

/** Server-only, deliberately non-persistent phase clock for CHAOS. */
final class ChaosCycle {
    /** How long before a switch players are warned. */
    private static final int WARNING_TICKS = 200;
    private static final int PHASE_MIN_TICKS = 900;
    private static final int PHASE_RANDOM_TICKS = 901;

    private ChaosPhase phase = ChaosPhase.NONE;
    private int ticksLeft;

    ChaosPhase tick(boolean chaos, Random random) {
        if (!chaos) {
            reset();
        } else if (phase == ChaosPhase.NONE || --ticksLeft <= 0) {
            advance(true, random);
        }
        return phase;
    }

    /** CHAOS starts hot and then alternates directly between HOT and COLD. */
    ChaosPhase advance(boolean chaos, Random random) {
        if (!chaos) {
            reset();
            return phase;
        }
        phase = phase == ChaosPhase.HOT ? ChaosPhase.COLD : ChaosPhase.HOT;
        ticksLeft = PHASE_MIN_TICKS + random.nextInt(PHASE_RANDOM_TICKS);
        return phase;
    }

    /** True once per phase, shortly before the switch. */
    boolean isWarningDue() {
        return phase != ChaosPhase.NONE && ticksLeft == WARNING_TICKS;
    }

    ChaosPhase upcoming() {
        return phase == ChaosPhase.HOT ? ChaosPhase.COLD : ChaosPhase.HOT;
    }

    void reset() {
        phase = ChaosPhase.NONE;
        ticksLeft = 0;
    }
}
