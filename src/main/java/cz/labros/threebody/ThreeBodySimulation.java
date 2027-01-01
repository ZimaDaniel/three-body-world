package cz.labros.threebody;

import java.util.ArrayList;
import java.util.List;
import java.util.Random;

/**
 * Deterministic three-dimensional gravitational three-body system.
 *
 * The server owns the physical simulation. The stellar system is integrated
 * around its barycentre with velocity-Verlet, while the passive planet follows
 * a deterministic circular orbit around that barycentre. The planet does not
 * exert gravity on the stars.
 */
final class ThreeBodySimulation {
    private static final double G = 1.0;
    private static final double SOFTENING = 0.035;
    private static final double STABILITY_TETHER_STRENGTH = 0.10;
    private static final double STABILITY_TETHER_RADIUS = 5.0;
    private static final double MIN_OBSERVER_DISTANCE = 0.05;
    private static final double PLANET_ORBIT_RADIUS = 3.0;
    private static final long PLANET_ORBIT_PERIOD_TICKS = 216_000L;
    private static final double RADIATION_COMPENSATION = 2.6;
    private static final double ALPHA_LUMINOSITY = 12.10;
    private static final double PLANET_AXIAL_TILT_RADIANS = Math.toRadians(23.4);
    private static final double OBSERVER_LATITUDE_RADIANS = Math.toRadians(35.0);
    private static final double MAX_RESTORABLE_POSITION_RADIUS = 25.0;
    private static final double MAX_RESTORABLE_SPEED = 10.0;

    private static final Vec3 PLANET_SPIN_AXIS = new Vec3(
            Math.sin(PLANET_AXIAL_TILT_RADIANS),
            Math.cos(PLANET_AXIAL_TILT_RADIANS),
            0.0
    ).normalized();

    private static final Vec3 EQUATORIAL_REFERENCE = new Vec3(
            Math.cos(PLANET_AXIAL_TILT_RADIANS),
            -Math.sin(PLANET_AXIAL_TILT_RADIANS),
            0.0
    );

    /*
     * Apparent scale is normalized so that Alpha's initial angular radius
     * is approximately 1.0. The value is a rendering reference only; the
     * actual scale still changes with each star's distance from the observer.
     */
    private static final double REFERENCE_ANGULAR_RADIUS =
            Math.atan(0.20 / 2.11427629);

    private final List<Star> stars;

    private ThreeBodySimulation(List<Star> stars) {
        this.stars = List.copyOf(stars);
    }

    /**
     * Rejects non-finite or escaped persisted states before they enter the
     * live simulation. The position limit is five times the stability-tether
     * radius, leaving ample room for normal chaotic excursions while catching
     * states that can no longer be considered part of the intended system.
     */
    static boolean isRestorableState(double[] state) {
        if (state == null || (state.length != 12 && state.length != 18)) {
            return false;
        }

        for (int star = 0; star < 3; star++) {
            int offset = star * (state.length == 18 ? 6 : 4);
            double x = state[offset];
            double y = state[offset + 1];
            double z = state.length == 18 ? state[offset + 2] : 0.0;
            int velocityOffset = state.length == 18 ? offset + 3 : offset + 2;
            double vx = state[velocityOffset];
            double vy = state[velocityOffset + 1];
            double vz = state.length == 18 ? state[velocityOffset + 2] : 0.0;

            if (!Double.isFinite(x) || !Double.isFinite(y) || !Double.isFinite(z)
                    || !Double.isFinite(vx) || !Double.isFinite(vy)
                    || !Double.isFinite(vz)) {
                return false;
            }

            double positionSquared = x * x + y * y + z * z;
            double velocitySquared = vx * vx + vy * vy + vz * vz;
            if (positionSquared > MAX_RESTORABLE_POSITION_RADIUS
                    * MAX_RESTORABLE_POSITION_RADIUS
                    || velocitySquared > MAX_RESTORABLE_SPEED
                    * MAX_RESTORABLE_SPEED) {
                return false;
            }
        }

        return true;
    }

    /**
     * Restores a current 18-value 3D state or migrates the former 12-value
     * 2D state. The old state is lifted into 3D with zero Z coordinates,
     * then recentered using the new stellar masses so the stellar system
     * remains centred on its barycentre.
     */
    static ThreeBodySimulation fromState(double[] state) {
        if (state == null || (state.length != 12 && state.length != 18)) {
            throw new IllegalArgumentException(
                    "Three-body state must contain 12 legacy or 18 3D values"
            );
        }

        List<Star> restored = new ArrayList<>(3);
        double[] masses = {1.20, 0.60, 0.90};
        double[] radii = {0.20, 0.08, 0.12};
        double[] luminosities = {ALPHA_LUMINOSITY, 2.88, 4.32};

        if (state.length == 18) {
            for (int i = 0; i < 3; i++) {
                int offset = i * 6;
                restored.add(new Star(
                        masses[i],
                        radii[i],
                        luminosities[i],
                        new Vec3(
                                state[offset],
                                state[offset + 1],
                                state[offset + 2]
                        ),
                        new Vec3(
                                state[offset + 3],
                                state[offset + 4],
                                state[offset + 5]
                        )
                ));
            }
        } else {
            for (int i = 0; i < 3; i++) {
                int offset = i * 4;
                restored.add(new Star(
                        masses[i],
                        radii[i],
                        luminosities[i],
                        new Vec3(state[offset], state[offset + 1], 0.0),
                        new Vec3(state[offset + 2], state[offset + 3], 0.0)
                ));
            }
            recenterAtBarycentre(restored);
        }

        return new ThreeBodySimulation(restored);
    }

    /** Serializes position and velocity in stable Alpha, Beta, Gamma order. */
    double[] saveState() {
        double[] state = new double[18];
        for (int i = 0; i < stars.size(); i++) {
            Star star = stars.get(i);
            int offset = i * 6;
            state[offset] = star.position.x();
            state[offset + 1] = star.position.y();
            state[offset + 2] = star.position.z();
            state[offset + 3] = star.velocity.x();
            state[offset + 4] = star.velocity.y();
            state[offset + 5] = star.velocity.z();
        }
        return state;
    }

    static ThreeBodySimulation createDefault() {
        return createDefault(0L);
    }

    /**
     * Creates an asymmetric, non-coplanar initial system. Its total
     * centre-of-mass position and velocity are zero, making the origin the
     * stable reference point around which the passive planet orbits.
     */
    static ThreeBodySimulation createDefault(long worldSeed) {
        List<Star> base = new ArrayList<>(List.of(
                // Alpha: largest physical radius and highest luminosity.
                new Star(
                        1.20, 0.20, ALPHA_LUMINOSITY,
                        new Vec3(-2.241628, -0.005885, 0.22),
                        new Vec3(-0.011414, -0.120515, 0.012)
                ),
                // Beta: smallest physical radius.
                new Star(
                        0.60, 0.08, 2.88,
                        new Vec3(2.253173, -1.422636, -0.18),
                        new Vec3(0.118115, -0.527155, -0.018)
                ),
                // Gamma: medium physical radius.
                new Star(
                        0.90, 0.12, 4.32,
                        new Vec3(1.102139, 0.967776, 0.31),
                        new Vec3(-0.106701, 0.647671, 0.006)
                )
        ));

        recenterAtBarycentre(base);

        Random random = new Random(worldSeed ^ 0x3B0D1A5E7C9L);
        double yaw = random.nextDouble() * Math.PI * 2.0;
        double tilt = (random.nextDouble() - 0.5) * 0.20;
        double roll = random.nextDouble() * Math.PI * 2.0;
        double cosYaw = Math.cos(yaw);
        double sinYaw = Math.sin(yaw);
        double cosTilt = Math.cos(tilt);
        double sinTilt = Math.sin(tilt);
        double cosRoll = Math.cos(roll);
        double sinRoll = Math.sin(roll);

        List<Star> rotated = new ArrayList<>(3);
        for (Star star : base) {
            Vec3 position = rotateZ(star.position, cosRoll, sinRoll);
            Vec3 velocity = rotateZ(star.velocity, cosRoll, sinRoll);
            position = rotateX(position, cosTilt, sinTilt);
            velocity = rotateX(velocity, cosTilt, sinTilt);
            position = rotateY(position, cosYaw, sinYaw);
            velocity = rotateY(velocity, cosYaw, sinYaw);

            rotated.add(new Star(
                    star.mass,
                    star.radius,
                    star.luminosity,
                    position,
                    velocity.multiply(1.04)
            ));
        }

        // Rigid rotations preserve all pair distances, speeds, energy and
        // barycentre constraints. The seed changes the system's 3D orientation
        // without perturbing the calibrated gravitational initial conditions.
        return new ThreeBodySimulation(rotated);
    }

    private static void recenterAtBarycentre(List<Star> bodies) {
        double totalMass = 0.0;
        Vec3 weightedPosition = new Vec3(0.0, 0.0, 0.0);
        Vec3 weightedVelocity = new Vec3(0.0, 0.0, 0.0);

        for (Star star : bodies) {
            totalMass += star.mass;
            weightedPosition = weightedPosition.add(
                    star.position.multiply(star.mass)
            );
            weightedVelocity = weightedVelocity.add(
                    star.velocity.multiply(star.mass)
            );
        }

        Vec3 centre = weightedPosition.multiply(1.0 / totalMass);
        Vec3 centreVelocity = weightedVelocity.multiply(1.0 / totalMass);

        for (Star star : bodies) {
            star.position = star.position.subtract(centre);
            star.velocity = star.velocity.subtract(centreVelocity);
        }
    }

    private static Vec3 rotateZ(Vec3 vector, double cos, double sin) {
        return new Vec3(
                vector.x() * cos - vector.y() * sin,
                vector.x() * sin + vector.y() * cos,
                vector.z()
        );
    }

    private static Vec3 rotateX(Vec3 vector, double cos, double sin) {
        return new Vec3(
                vector.x(),
                vector.y() * cos - vector.z() * sin,
                vector.y() * sin + vector.z() * cos
        );
    }

    private static Vec3 rotateY(Vec3 vector, double cos, double sin) {
        return new Vec3(
                vector.x() * cos + vector.z() * sin,
                vector.y(),
                -vector.x() * sin + vector.z() * cos
        );
    }

    void advance(double dt) {
        Vec3[] a0 = accelerations();

        for (int i = 0; i < stars.size(); i++) {
            Star star = stars.get(i);
            star.position = star.position
                    .add(star.velocity.multiply(dt))
                    .add(a0[i].multiply(0.5 * dt * dt));
        }

        Vec3[] a1 = accelerations();

        for (int i = 0; i < stars.size(); i++) {
            Star star = stars.get(i);
            star.velocity = star.velocity.add(
                    a0[i].add(a1[i]).multiply(0.5 * dt)
            );
        }
    }

    private Vec3[] accelerations() {
        Vec3[] result = new Vec3[stars.size()];

        for (int i = 0; i < stars.size(); i++) {
            Vec3 acceleration = new Vec3(0.0, 0.0, 0.0);
            Star a = stars.get(i);

            for (int j = 0; j < stars.size(); j++) {
                if (i == j) {
                    continue;
                }

                Star b = stars.get(j);
                Vec3 delta = b.position.subtract(a.position);
                double distanceSquared =
                        delta.lengthSquared() + SOFTENING * SOFTENING;
                double factor = G * b.mass
                        / (distanceSquared * Math.sqrt(distanceSquared));

                acceleration = acceleration.add(delta.multiply(factor));
            }

            result[i] = acceleration;
        }

        // A weak barycentre-relative restoring acceleration prevents long-term
        // stellar escape while preserving zero net force on the three-body
        // system. The mass-weighted mean is removed so the tether cannot
        // accelerate the system barycentre.
        Vec3[] tetherAccelerations = new Vec3[stars.size()];
        Vec3 meanTetherAcceleration = new Vec3(0.0, 0.0, 0.0);
        double totalMass = 0.0;

        for (int i = 0; i < stars.size(); i++) {
            Star star = stars.get(i);
            double radius = star.position.length();
            Vec3 tetherAcceleration = radius > STABILITY_TETHER_RADIUS
                    ? star.position.multiply(
                            -STABILITY_TETHER_STRENGTH
                                    * (radius - STABILITY_TETHER_RADIUS)
                                    / radius
                    )
                    : new Vec3(0.0, 0.0, 0.0);

            tetherAccelerations[i] = tetherAcceleration;
            meanTetherAcceleration = meanTetherAcceleration.add(
                    tetherAcceleration.multiply(star.mass)
            );
            totalMass += star.mass;
        }

        meanTetherAcceleration = meanTetherAcceleration.multiply(
                1.0 / totalMass
        );

        for (int i = 0; i < stars.size(); i++) {
            result[i] = result[i].add(
                    tetherAccelerations[i].subtract(meanTetherAcceleration)
            );
        }

        return result;
    }

    /**
     * Returns the star's apparent azimuth in the rotating observer frame.
     * Zero degrees points along +Z; positive angles turn toward +X.
     */
    double getStarYawDegrees(
            int index,
            double planetRotationRadians,
            long worldTime
    ) {
        Vec3 direction = getObserverVector(
                index, planetRotationRadians, worldTime
        );
        return Math.toDegrees(Math.atan2(direction.x(), direction.z()));
    }

    /**
     * Returns the polar angle used by the existing sky mixin:
     * 0 degrees is overhead, 90 degrees is the horizon, and 180 degrees
     * is directly below the observer.
     */
    double getStarPitchDegrees(
            int index,
            double planetRotationRadians,
            long worldTime
    ) {
        Vec3 direction = getObserverVector(
                index, planetRotationRadians, worldTime
        );
        double distance = Math.max(MIN_OBSERVER_DISTANCE, direction.length());
        double vertical = clamp(direction.y() / distance, -1.0, 1.0);
        return Math.toDegrees(Math.acos(vertical));
    }

    private Vec3 getObserverVector(
            int index,
            double planetRotationRadians,
            long worldTime
    ) {
        Vec3 position = stars.get(index).position.subtract(
                getPlanetPosition(worldTime)
        );

        // The observer is fixed to the rotating planetary surface. The spin
        // axis is tilted relative to the system's reference Y axis, while the
        // observer is placed at a fixed geographic latitude. Rotating the
        // complete local basis (rather than only the horizontal coordinates)
        // makes stellar elevation change naturally over a planetary day.
        Vec3 upAtZero = EQUATORIAL_REFERENCE.multiply(
                Math.cos(OBSERVER_LATITUDE_RADIANS)
        ).add(PLANET_SPIN_AXIS.multiply(
                Math.sin(OBSERVER_LATITUDE_RADIANS)
        )).normalized();
        Vec3 eastAtZero = PLANET_SPIN_AXIS.cross(upAtZero).normalized();
        Vec3 forwardAtZero = upAtZero.cross(eastAtZero).normalized();

        Vec3 up = rotateAroundAxis(
                upAtZero, PLANET_SPIN_AXIS, planetRotationRadians
        );
        Vec3 east = rotateAroundAxis(
                eastAtZero, PLANET_SPIN_AXIS, planetRotationRadians
        );
        Vec3 forward = rotateAroundAxis(
                forwardAtZero, PLANET_SPIN_AXIS, planetRotationRadians
        );

        return new Vec3(
                position.dot(east),
                position.dot(up),
                position.dot(forward)
        );
    }

    private static Vec3 rotateAroundAxis(
            Vec3 vector,
            Vec3 axis,
            double angleRadians
    ) {
        double cosine = Math.cos(angleRadians);
        double sine = Math.sin(angleRadians);
        return vector.multiply(cosine)
                .add(axis.cross(vector).multiply(sine))
                .add(axis.multiply(axis.dot(vector) * (1.0 - cosine)));
    }

    /** Angular-size based rendering scale, including real planet-to-star distance. */
    double getApparentScale(int index, long worldTime) {
        Star star = stars.get(index);
        double distance = Math.max(
                MIN_OBSERVER_DISTANCE,
                star.position.subtract(getPlanetPosition(worldTime)).length()
        );
        double angularRadius = Math.atan(star.radius / distance);
        return clamp(
                angularRadius / REFERENCE_ANGULAR_RADIUS,
                0.10,
                2.50
        );
    }

    /** Elevation of each star above the observer's horizon, in degrees. */
    double[] getSunElevationsDegrees(
            double planetRotationRadians,
            long worldTime
    ) {
        double[] elevations = new double[stars.size()];

        for (int i = 0; i < stars.size(); i++) {
            Vec3 direction = getObserverVector(
                    i, planetRotationRadians, worldTime
            );
            double distance = Math.max(
                    MIN_OBSERVER_DISTANCE,
                    direction.length()
            );
            double vertical = clamp(direction.y() / distance, -1.0, 1.0);
            elevations[i] = Math.toDegrees(Math.asin(vertical));
        }

        return elevations;
    }

    double getMaximumSunElevationDegrees(
            double planetRotationRadians,
            long worldTime
    ) {
        double maximum = -90.0;
        for (double elevation : getSunElevationsDegrees(
                planetRotationRadians, worldTime
        )) {
            maximum = Math.max(maximum, elevation);
        }
        return maximum;
    }

    /**
     * Relative irradiance from one star at the moving planetary observer.
     * The geometric inverse-square term is compensated by the calibrated
     * 2.6 multiplier so the median radiation remains near the former baseline.
     */
    double getStarRadiationIndex(int index, long worldTime) {
        Star star = stars.get(index);
        double distance = Math.max(
                MIN_OBSERVER_DISTANCE,
                star.position.subtract(getPlanetPosition(worldTime)).length()
        );
        return RADIATION_COMPENSATION * star.luminosity
                / (distance * distance);
    }

    /** Relative received radiation at the moving planetary observer. */
    double getRadiationIndex(long worldTime) {
        double total = 0.0;
        for (int i = 0; i < stars.size(); i++) {
            total += getStarRadiationIndex(i, worldTime);
        }
        return total;
    }

    /** Deterministic circular planetary orbit; no additional force is applied to the stars. */
    private static Vec3 getPlanetPosition(long worldTime) {
        long orbitTick = Math.floorMod(worldTime, PLANET_ORBIT_PERIOD_TICKS);
        double angle = (Math.PI * 2.0) * orbitTick / PLANET_ORBIT_PERIOD_TICKS;
        return new Vec3(
                PLANET_ORBIT_RADIUS * Math.cos(angle),
                PLANET_ORBIT_RADIUS * Math.sin(angle),
                0.0
        );
    }

    double getMinimumPairDistance() {
        double minimumSquared = Double.POSITIVE_INFINITY;
        for (int i = 0; i < stars.size(); i++) {
            for (int j = i + 1; j < stars.size(); j++) {
                minimumSquared = Math.min(
                        minimumSquared,
                        stars.get(i).position.subtract(stars.get(j).position)
                                .lengthSquared()
                );
            }
        }
        return Math.sqrt(minimumSquared);
    }

    double getMaximumPairDistance() {
        double maximumSquared = 0.0;
        for (int i = 0; i < stars.size(); i++) {
            for (int j = i + 1; j < stars.size(); j++) {
                maximumSquared = Math.max(
                        maximumSquared,
                        stars.get(i).position.subtract(stars.get(j).position)
                                .lengthSquared()
                );
            }
        }
        return Math.sqrt(maximumSquared);
    }

    double getTotalEnergy() {
        double kinetic = 0.0;
        double potential = 0.0;

        for (Star star : stars) {
            kinetic += 0.5 * star.mass * star.velocity.lengthSquared();
        }

        for (int i = 0; i < stars.size(); i++) {
            Star a = stars.get(i);
            for (int j = i + 1; j < stars.size(); j++) {
                Star b = stars.get(j);
                double distanceSquared =
                        a.position.subtract(b.position).lengthSquared()
                                + SOFTENING * SOFTENING;
                potential -= G * a.mass * b.mass / Math.sqrt(distanceSquared);
            }

            // Potential energy corresponding to the barycentre-relative
            // stability tether. Keeping it in the diagnostic total is
            // necessary for meaningful energy-drift measurements.
            double radius = a.position.length();
            double extension = Math.max(
                    0.0,
                    radius - STABILITY_TETHER_RADIUS
            );
            potential += 0.5 * a.mass * STABILITY_TETHER_STRENGTH
                    * extension * extension;
        }

        return kinetic + potential;
    }

    double getTotalLinearMomentumMagnitude() {
        Vec3 momentum = new Vec3(0.0, 0.0, 0.0);
        for (Star star : stars) {
            momentum = momentum.add(star.velocity.multiply(star.mass));
        }
        return momentum.length();
    }

    /**
     * Signed Y component of total angular momentum. It determines the
     * direction of the planet's observer-frame rotation, as before.
     */
    double getOrbitalAngularMomentum() {
        double angularMomentumY = 0.0;
        for (Star star : stars) {
            Vec3 r = star.position;
            Vec3 v = star.velocity;
            angularMomentumY += star.mass * (r.z() * v.x() - r.x() * v.z());
        }
        return angularMomentumY;
    }

    double getStarDistance(int index, long worldTime) {
        return stars.get(index).position.subtract(
                getPlanetPosition(worldTime)
        ).length();
    }

    private static double clamp(double value, double minimum, double maximum) {
        return Math.max(minimum, Math.min(maximum, value));
    }
}
