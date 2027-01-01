package cz.labros.threebody;

/**
 * Physical properties and instantaneous state of one star.
 *
 * The order is fixed throughout the project:
 * Alpha is the largest, Gamma is medium-sized, and Beta is the smallest.
 * Mass, radius and luminosity remain independent physical parameters.
 */
final class Star {
    final double mass;
    final double radius;
    final double luminosity;
    Vec3 position;
    Vec3 velocity;

    Star(
            double mass,
            double radius,
            double luminosity,
            Vec3 position,
            Vec3 velocity
    ) {
        this.mass = mass;
        this.radius = radius;
        this.luminosity = luminosity;
        this.position = position;
        this.velocity = velocity;
    }
}
