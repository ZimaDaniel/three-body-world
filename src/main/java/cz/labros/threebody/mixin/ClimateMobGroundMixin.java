package cz.labros.threebody.mixin;

import net.minecraft.entity.mob.GhastEntity;
import cz.labros.threebody.ClimateTerrain;
import cz.labros.threebody.FirestormSpawnController;
import net.minecraft.entity.mob.MobEntity;
import net.minecraft.util.math.Vec3d;
import net.minecraft.world.World;
import org.spongepowered.asm.mixin.Mixin;
import org.spongepowered.asm.mixin.Unique;
import org.spongepowered.asm.mixin.injection.At;
import org.spongepowered.asm.mixin.injection.Inject;
import org.spongepowered.asm.mixin.injection.callback.CallbackInfo;

/** Keeps the summoned magma cubes and blazes above land, off water and ice. */
@Mixin(MobEntity.class)
abstract class ClimateMobGroundMixin {
    @Unique
    private Vec3d threebodyworld$lastLandPos;

    @Inject(method = "tickMovement", at = @At("TAIL"))
    private void threebodyworld$stayOverLand(CallbackInfo ci) {
        MobEntity mob = (MobEntity) (Object) this;
        World world = mob.getEntityWorld();
        if (world.isClient()
                || mob instanceof GhastEntity
                || !mob.getCommandTags().contains(FirestormSpawnController.TAG)) {
            return;
        }

        Vec3d velocity = mob.getVelocity();
        if (!ClimateTerrain.isOverWaterOrIce(world, mob.getX(), mob.getY(), mob.getZ())) {
            threebodyworld$lastLandPos = new Vec3d(mob.getX(), mob.getY(), mob.getZ());
            // Look a few ticks ahead and stop before the shore.
            if (ClimateTerrain.isOverWaterOrIce(world,
                    mob.getX() + velocity.x * 4.0,
                    mob.getY(),
                    mob.getZ() + velocity.z * 4.0)) {
                mob.setVelocity(0.0, velocity.y, 0.0);
            }
        } else if (threebodyworld$lastLandPos != null) {
            mob.setPosition(threebodyworld$lastLandPos.x,
                    threebodyworld$lastLandPos.y, threebodyworld$lastLandPos.z);
            mob.setVelocity(0.0, 0.0, 0.0);
            mob.setYaw(mob.getYaw() + 180.0F);
        }
    }
}
