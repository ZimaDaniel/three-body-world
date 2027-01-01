package cz.labros.threebody;

/**
 * Planet climate controller. Radiation is filtered through thermal inertia,
 * then classified with hysteresis so the era does not flicker at boundaries.
 * All transition counters are persisted with the world's orbit state.
 */
final class ClimateState {
    private static final double MAX_RADIATION = 30.0;

    private double thermalIndex = 1.0;
    private double previousRadiation = 1.0;
    private ClimateEra era = ClimateEra.STABLE;
    private ClimateEra candidateEra = ClimateEra.STABLE;
    private int stableTicks;
    private int recoveryTicks;

    void tick(double radiation) {
        double bounded = clamp(radiation, 0.0, MAX_RADIATION, 1.0);
        previousRadiation = bounded;

        // Preserve the existing thermal inertia: the planet responds gradually
        // to changing radiation at the same rate as before.
        thermalIndex += (bounded - thermalIndex) * 0.045;

        ClimateEra candidate = classify(thermalIndex);
        if (candidate == ClimateEra.STABLE && era != ClimateEra.STABLE) {
            // Recovery is deliberately slower than the onset of a catastrophe.
            stableTicks = 0;
            candidateEra = ClimateEra.STABLE;
            recoveryTicks++;
            if (recoveryTicks >= 60) {
                era = ClimateEra.STABLE;
                recoveryTicks = 0;
            }
            return;
        }

        recoveryTicks = 0;
        if (candidate == era) {
            stableTicks = 0;
            candidateEra = candidate;
            return;
        }

        // A different candidate starts a new uninterrupted persistence interval.
        // Progress accumulated for one candidate can never trigger another era.
        if (candidate != candidateEra) {
            candidateEra = candidate;
            stableTicks = 1;
        } else {
            stableTicks++;
        }

        int required = isCatastrophic(candidate) ? 80 : 120;
        if (stableTicks >= required) {
            era = candidate;
            stableTicks = 0;
            candidateEra = candidate;
        }
    }

    /**
     * Returns whether the current candidate transition has reached its warning
     * point. Onset transitions warn halfway through their existing persistence
     * interval; recovery toward STABLE warns halfway through its 60-step interval.
     */
    boolean isTransitionWarningDue() {
        if (candidateEra == era) {
            return false;
        }

        if (candidateEra == ClimateEra.STABLE) {
            return recoveryTicks >= 30;
        }

        int warningThreshold = isCatastrophic(candidateEra) ? 40 : 60;
        return stableTicks >= warningThreshold;
    }

    private ClimateEra classify(double value) {
        if (value < 2.2) return ClimateEra.DEEP_FREEZE;
        if (value < 3.0) return ClimateEra.COLD;
        if (value < 5.5) return ClimateEra.STABLE;
        if (value < 7.0) return ClimateEra.HEAT;
        if (value < 14.0) return ClimateEra.FIRESTORM;
        return ClimateEra.CHAOS;
    }

    private boolean isCatastrophic(ClimateEra candidate) {
        return candidate == ClimateEra.DEEP_FREEZE
                || candidate == ClimateEra.FIRESTORM
                || candidate == ClimateEra.CHAOS;
    }

    void reset() {
        thermalIndex = 1.0;
        previousRadiation = 1.0;
        era = ClimateEra.STABLE;
        candidateEra = ClimateEra.STABLE;
        stableTicks = 0;
        recoveryTicks = 0;
    }

    void restore(
            double savedThermalIndex,
            double savedRadiation,
            ClimateEra savedEra,
            ClimateEra savedCandidateEra,
            int savedStableTicks,
            int savedRecoveryTicks
    ) {
        thermalIndex = clamp(savedThermalIndex, 0.0, MAX_RADIATION, 1.0);
        previousRadiation = clamp(savedRadiation, 0.0, MAX_RADIATION, 1.0);
        era = savedEra == null ? ClimateEra.STABLE : savedEra;
        candidateEra = savedCandidateEra == null ? era : savedCandidateEra;
        stableTicks = Math.max(0, Math.min(120, savedStableTicks));
        recoveryTicks = Math.max(0, Math.min(60, savedRecoveryTicks));

        if (candidateEra == era) {
            stableTicks = 0;
        }
        // Recovery progress is meaningful only while a non-stable era is
        // recovering toward STABLE.
        if (era == ClimateEra.STABLE || candidateEra != ClimateEra.STABLE) {
            recoveryTicks = 0;
        }
    }

    private static double clamp(double value, double minimum, double maximum, double fallback) {
        if (!Double.isFinite(value)) return fallback;
        return Math.max(minimum, Math.min(maximum, value));
    }

    ClimateEra era() { return era; }
    double thermalIndex() { return thermalIndex; }
    double radiation() { return previousRadiation; }
    ClimateEra candidateEra() { return candidateEra; }
    int stableTicks() { return stableTicks; }
    int recoveryTicks() { return recoveryTicks; }
}
