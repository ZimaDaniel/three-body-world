package cz.labros.threebody;

/** Transient gameplay phase active only while the authoritative era is CHAOS. */
public enum ChaosPhase {
    NONE,
    HOT,
    COLD;

    public ClimateEra mechanics(ClimateEra era) {
        return switch (this) {
            case NONE -> era;
            case HOT -> ClimateEra.FIRESTORM;
            case COLD -> ClimateEra.DEEP_FREEZE;
        };
    }
}
