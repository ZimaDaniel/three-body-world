package cz.labros.threebody;

import net.minecraft.client.MinecraftClient;
import net.minecraft.client.particle.Particle;
import net.minecraft.client.sound.MovingSoundInstance;
import net.minecraft.client.sound.SoundInstance;
import net.minecraft.entity.LivingEntity;
import net.minecraft.entity.decoration.ArmorStandEntity;
import net.minecraft.entity.mob.SlimeEntity;
import net.minecraft.entity.passive.GolemEntity;
import net.minecraft.particle.ParticleEffect;
import net.minecraft.particle.ParticleTypes;
import net.minecraft.registry.tag.EntityTypeTags;
import net.minecraft.registry.tag.FluidTags;
import net.minecraft.sound.SoundCategory;
import net.minecraft.sound.SoundEvent;
import net.minecraft.sound.SoundEvents;
import net.minecraft.util.math.BlockPos;
import net.minecraft.util.math.Direction;
import net.minecraft.util.math.Vec3d;
import net.minecraft.util.math.random.Random;
import net.minecraft.world.Heightmap;
import net.minecraft.world.LightType;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

/** Client-only atmosphere: FIRESTORM ash and ambience, wind and breath in the cold. */
public final class ClimateClientEffects {
    private static final int ASH_ATTEMPTS_PER_TICK = 40;
    private static final int BREATH_INTERVAL_TICKS = 60;
    private static final double BREATH_RADIUS = 20.0;

    /** Loops played together; a single one cannot exceed volume 1. */
    private static final SoundEvent[] AMBIENCE_LAYERS = {
            SoundEvents.AMBIENT_NETHER_WASTES_LOOP.value(),
            SoundEvents.AMBIENT_NETHER_WASTES_LOOP.value(),
            SoundEvents.AMBIENT_BASALT_DELTAS_LOOP.value()
    };
    private static final Ambience[] ambience =
            new Ambience[AMBIENCE_LAYERS.length];
    private static int ambienceRetryTicks;
    /** The elytra flight loop is a plain rush of wind; two pitches thicken it. */
    private static final float[] WIND_PITCHES = {0.75F, 1.05F};
    private static final Ambience[] wind = new Ambience[WIND_PITCHES.length];
    private static int windRetryTicks;
    /** As loud as vanilla rain; the full roar belongs to DEEP_FREEZE. */
    private static final float COLD_WIND_VOLUME = 0.1F;
    private static float windVolume = 1.0F;

    private static final int MAX_BUBBLE_COLUMNS = 24;
    private static final int BUBBLE_RADIUS = 24;
    private static final int BUBBLE_MAX_DEPTH = 10;
    private static final List<BubbleColumn> bubbleColumns = new ArrayList<>();

    private ClimateClientEffects() {
    }

    static void reset() {
        java.util.Arrays.fill(ambience, null);
        ambienceRetryTicks = 0;
        java.util.Arrays.fill(wind, null);
        windRetryTicks = 0;
        bubbleColumns.clear();
    }

    static void tick(MinecraftClient client, ClimateEra mechanics) {
        if (client.isPaused()) {
            return;
        }
        boolean firestorm = mechanics == ClimateEra.FIRESTORM
                && client.world.getRegistryKey().equals(net.minecraft.world.World.OVERWORLD);
        if (firestorm) {
            spawnAsh(client);
            keepAmbience(client);
            boilWater(client);
        } else {
            bubbleColumns.clear();
        }
        boolean cold = (mechanics == ClimateEra.COLD || mechanics == ClimateEra.DEEP_FREEZE)
                && client.world.getRegistryKey().equals(net.minecraft.world.World.OVERWORLD);
        if (cold) {
            windVolume = mechanics == ClimateEra.COLD ? COLD_WIND_VOLUME : 1.0F;
            keepWind(client);
        }
        for (Ambience layer : wind) {
            if (layer != null) {
                layer.active = cold;
            }
        }
        for (Ambience layer : ambience) {
            if (layer != null) {
                layer.active = firestorm;
            }
        }
        if (cold) {
            spawnBreath(client);
        }
    }

    private static void spawnAsh(MinecraftClient client) {
        Random random = client.world.random;
        for (int attempt = 0; attempt < ASH_ATTEMPTS_PER_TICK; attempt++) {
            double x = client.player.getX() + random.nextDouble() * 32.0 - 16.0;
            double y = client.player.getY() + random.nextDouble() * 14.0 - 3.0;
            double z = client.player.getZ() + random.nextDouble() * 32.0 - 16.0;
            if (!isOpenAir(client, x, y, z)) {
                continue;
            }
            client.particleManager.addParticle(
                    random.nextInt(4) == 0 ? ParticleTypes.WHITE_ASH : ParticleTypes.ASH,
                    x, y, z, 0.0, 0.0, 0.0);
        }

        if (random.nextInt(3) == 0) {
            double x = client.player.getX() + random.nextDouble() * 16.0 - 8.0;
            double y = client.player.getY() + random.nextDouble() * 4.0;
            double z = client.player.getZ() + random.nextDouble() * 16.0 - 8.0;
            if (isOpenAir(client, x, y, z)) {
                client.particleManager.addParticle(ParticleTypes.SMALL_FLAME, x, y, z,
                        (random.nextDouble() - 0.5) * 0.02,
                        0.01 + random.nextDouble() * 0.02,
                        (random.nextDouble() - 0.5) * 0.02);
            }
        }
    }

    /**
     * Short-lived columns of rising bubbles in open water. Particles only: no
     * blocks are placed and nothing is pushed.
     */
    private static void boilWater(MinecraftClient client) {
        Random random = client.world.random;
        if (bubbleColumns.size() < MAX_BUBBLE_COLUMNS && random.nextInt(3) == 0) {
            addBubbleColumn(client);
        }

        Iterator<BubbleColumn> iterator = bubbleColumns.iterator();
        while (iterator.hasNext()) {
            BubbleColumn column = iterator.next();
            BlockPos bottom = column.bottom;
            if (--column.ticksLeft <= 0
                    || !client.world.getFluidState(bottom).isIn(FluidTags.WATER)) {
                iterator.remove();
                continue;
            }
            for (int i = 0; i < 2; i++) {
                client.particleManager.addParticle(ParticleTypes.BUBBLE_COLUMN_UP,
                        bottom.getX() + 0.3 + random.nextDouble() * 0.4,
                        bottom.getY() + random.nextDouble() * column.height,
                        bottom.getZ() + 0.3 + random.nextDouble() * 0.4,
                        0.0, 0.04, 0.0);
            }
            if (random.nextInt(100) == 0) {
                client.world.playSoundClient(
                        bottom.getX() + 0.5, bottom.getY() + column.height,
                        bottom.getZ() + 0.5,
                        SoundEvents.BLOCK_BUBBLE_COLUMN_UPWARDS_AMBIENT,
                        SoundCategory.BLOCKS, 0.6F, 0.9F + random.nextFloat() * 0.2F,
                        false);
            }
        }
    }

    private static void addBubbleColumn(MinecraftClient client) {
        Random random = client.world.random;
        int x = client.player.getBlockX() + random.nextInt(BUBBLE_RADIUS * 2 + 1) - BUBBLE_RADIUS;
        int z = client.player.getBlockZ() + random.nextInt(BUBBLE_RADIUS * 2 + 1) - BUBBLE_RADIUS;
        if (!client.world.isChunkLoaded(x >> 4, z >> 4)) {
            return;
        }

        BlockPos surface = new BlockPos(
                x, client.world.getTopY(Heightmap.Type.MOTION_BLOCKING, x, z) - 1, z);
        if (!client.world.getFluidState(surface).isIn(FluidTags.WATER)
                || !client.world.isSkyVisible(surface.up())) {
            return;
        }

        BlockPos.Mutable bottom = surface.mutableCopy();
        int height = 1;
        while (height < BUBBLE_MAX_DEPTH
                && client.world.getFluidState(bottom.down()).isIn(FluidTags.WATER)) {
            bottom.move(Direction.DOWN);
            height++;
        }
        bubbleColumns.add(new BubbleColumn(bottom.toImmutable(), height,
                60 + random.nextInt(101)));
    }

    private static final class BubbleColumn {
        private final BlockPos bottom;
        private final int height;
        private int ticksLeft;

        private BubbleColumn(BlockPos bottom, int height, int ticksLeft) {
            this.bottom = bottom;
            this.height = height;
            this.ticksLeft = ticksLeft;
        }
    }

    private static boolean isOpenAir(MinecraftClient client, double x, double y, double z) {
        BlockPos pos = BlockPos.ofFloored(x, y, z);
        return client.world.isChunkLoaded(pos.getX() >> 4, pos.getZ() >> 4)
                && client.world.getBlockState(pos).isAir()
                && client.world.isSkyVisible(pos);
    }

    private static void keepAmbience(MinecraftClient client) {
        if (ambienceRetryTicks > 0) {
            ambienceRetryTicks--;
            return;
        }
        for (int i = 0; i < ambience.length; i++) {
            if (ambience[i] == null || ambience[i].isDone()
                    || !client.getSoundManager().isPlaying(ambience[i])) {
                ambience[i] = new Ambience(client, AMBIENCE_LAYERS[i], 1.0F, false);
                client.getSoundManager().play(ambience[i]);
                ambienceRetryTicks = 40;
            }
        }
    }

    private static void keepWind(MinecraftClient client) {
        if (windRetryTicks > 0) {
            windRetryTicks--;
            return;
        }
        for (int i = 0; i < wind.length; i++) {
            if (wind[i] == null || wind[i].isDone()
                    || !client.getSoundManager().isPlaying(wind[i])) {
                wind[i] = new Ambience(client, SoundEvents.ITEM_ELYTRA_FLYING, WIND_PITCHES[i], true);
                client.getSoundManager().play(wind[i]);
                windRetryTicks = 40;
            }
        }
    }

    private static void spawnBreath(MinecraftClient client) {
        for (LivingEntity entity : client.world.getEntitiesByClass(
                LivingEntity.class,
                client.player.getBoundingBox().expand(BREATH_RADIUS),
                LivingEntity::isAlive)) {
            int phase = (entity.age + entity.getId() * 17) % BREATH_INTERVAL_TICKS;
            boolean self = entity == client.player;
            boolean firstPerson = self && client.options.getPerspective().isFirstPerson();
            // Own exhale lasts half a second so it can be noticed; others puff once.
            boolean exhaling = firstPerson ? phase < 10 && phase % 2 == 0 : phase == 0;
            if (!exhaling || !canSeeBreath(client, entity)) {
                continue;
            }

            Vec3d look = entity.getRotationVec(1.0F);
            if (firstPerson) {
                Vec3d mouth = entity.getEyePos()
                        .add(look.multiply(0.7))
                        .add(0.0, -0.18, 0.0);
                Vec3d motion = entity.getVelocity();
                addPuff(client, ParticleTypes.CLOUD, mouth, 0.4F,
                        look.x * 0.025 + motion.x, 0.004, look.z * 0.025 + motion.z);
                continue;
            }

            Vec3d mouth = entity.getEyePos()
                    .add(look.multiply(0.4))
                    .add(0.0, -0.12, 0.0);
            for (int i = 0; i < 3; i++) {
                addPuff(client, ParticleTypes.WHITE_SMOKE, mouth, 0.6F,
                        look.x * 0.02, 0.004, look.z * 0.02);
            }
        }
    }

    private static boolean canSeeBreath(MinecraftClient client, LivingEntity entity) {
        // Sky light instead of direct sky visibility, so a tree does not stop it.
        return !entity.isInvisible()
                && !entity.isSpectator()
                && !entity.isSubmergedInWater()
                && !(entity instanceof ArmorStandEntity)
                && !(entity instanceof GolemEntity)
                && !(entity instanceof SlimeEntity)
                && !entity.getType().isIn(EntityTypeTags.UNDEAD)
                && client.world.getLightLevel(
                        LightType.SKY, BlockPos.ofFloored(entity.getEyePos())) >= 8;
    }

    private static void addPuff(
            MinecraftClient client,
            ParticleEffect type,
            Vec3d pos,
            float scale,
            double vx,
            double vy,
            double vz
    ) {
        Particle particle = client.particleManager.addParticle(
                type, pos.x, pos.y, pos.z, vx, vy, vz);
        if (particle != null) {
            particle.scale(scale);
        }
    }

    /** Looping vanilla sound with fade, muffled under a roof; wind also gusts. */
    private static final class Ambience extends MovingSoundInstance {
        private final MinecraftClient client;
        private boolean active = true;
        private final boolean gusting;
        private int age;

        private Ambience(MinecraftClient client, SoundEvent sound, float pitch, boolean gusting) {
            super(sound, SoundCategory.AMBIENT, SoundInstance.createRandom());
            this.client = client;
            this.gusting = gusting;
            this.pitch = pitch;
            // Offset the layers so their gusts do not coincide.
            this.age = (int) (pitch * 1000.0F);
            this.repeat = true;
            this.repeatDelay = 0;
            this.relative = true;
            this.attenuationType = SoundInstance.AttenuationType.NONE;
            this.volume = 0.01F;
        }

        @Override
        public void tick() {
            float target = 0.0F;
            if (active && client.player != null && client.world != null) {
                target = client.world.isSkyVisible(client.player.getBlockPos())
                        ? 1.0F : 0.2F;
                if (gusting) {
                    age++;
                    target *= windVolume * (0.8F + 0.2F * (float) Math.sin(age * 0.045F));
                }
            }
            volume += Math.max(-0.02F, Math.min(0.02F, target - volume));
            if (!active && volume <= 0.001F) {
                setDone();
            }
        }

        @Override
        public boolean shouldAlwaysPlay() {
            return true;
        }
    }
}
