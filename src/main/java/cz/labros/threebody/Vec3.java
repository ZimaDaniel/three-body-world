package cz.labros.threebody;

/**
 * Immutable three-dimensional vector used by the server-side stellar
 * simulation. All values are expressed in simulation units.
 */
record Vec3(double x, double y, double z) {
    Vec3 add(Vec3 other) {
        return new Vec3(x + other.x, y + other.y, z + other.z);
    }

    Vec3 subtract(Vec3 other) {
        return new Vec3(x - other.x, y - other.y, z - other.z);
    }

    Vec3 multiply(double scalar) {
        return new Vec3(x * scalar, y * scalar, z * scalar);
    }

    Vec3 cross(Vec3 other) {
        return new Vec3(
                y * other.z - z * other.y,
                z * other.x - x * other.z,
                x * other.y - y * other.x
        );
    }

    double dot(Vec3 other) {
        return x * other.x + y * other.y + z * other.z;
    }

    double lengthSquared() {
        return dot(this);
    }

    double length() {
        return Math.sqrt(lengthSquared());
    }

    Vec3 normalized() {
        double length = length();
        return length > 0.0 ? multiply(1.0 / length) : new Vec3(0.0, 0.0, 0.0);
    }
}
