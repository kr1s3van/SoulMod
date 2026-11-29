package com.codedex.soulmod.entity;

import net.minecraft.world.entity.EntityType;
import net.minecraft.world.entity.ai.attributes.AttributeSupplier;
import net.minecraft.world.entity.ai.attributes.Attributes;
import net.minecraft.world.entity.ai.goal.*;
import net.minecraft.world.entity.ai.goal.MeleeAttackGoal;
import net.minecraft.world.entity.ai.goal.target.HurtByTargetGoal;
import net.minecraft.network.syncher.EntityDataAccessor;
import net.minecraft.network.syncher.EntityDataSerializers;
import net.minecraft.network.syncher.SynchedEntityData;
import net.minecraft.world.entity.LivingEntity;
import net.minecraft.world.entity.monster.Monster;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.level.Level;
import net.minecraft.world.entity.monster.RangedAttackMob;
import net.minecraft.world.entity.ai.goal.RangedAttackGoal;
import net.minecraft.core.Direction;
import net.minecraft.sounds.SoundEvents;
import org.jetbrains.annotations.Nullable;

public class MournerEntity extends Monster implements RangedAttackMob {
    // On crée la "Clé" pour le haut-parleur
    private static final EntityDataAccessor<Boolean> ANGRY =
            SynchedEntityData.defineId(MournerEntity.class, EntityDataSerializers.BOOLEAN);

    public MournerEntity(EntityType<? extends Monster> pEntityType, Level pLevel) {
        super(pEntityType, pLevel);
        this.setNoGravity(true);
        this.moveControl = new net.minecraft.world.entity.ai.control.FlyingMoveControl(this, 20, true);
    }

    // On initialise le haut-parleur au démarrage du mob
    @Override
    protected void defineSynchedData(SynchedEntityData.Builder builder) {
        super.defineSynchedData(builder);
        builder.define(ANGRY, false); // Par défaut, pas fâché
    }

    // On force la mise à jour quand la cible change
    @Override
    public void setTarget(@Nullable LivingEntity target) {
        super.setTarget(target);
        // On met à jour le haut-parleur : si target n'est pas null, on est fâché
        this.entityData.set(ANGRY, target != null);
    }

    // 4. On modifie isAngry pour qu'il écoute le haut-parleur
    public boolean isAngry() {
        return this.entityData.get(ANGRY);
    }

    // Le mourner flotte à 1.5 bloc du sol
    @Override
    public void tick() {
        super.tick();

        // On cherche le vrai sol solide sous ses pieds (jusqu'à 4 blocs en dessous)
        if (!this.level().isClientSide && this.isAlive()) {
            double groundY = this.getY();
            for (int i = 1; i <= 4; i++) {
                net.minecraft.core.BlockPos checkPos = this.blockPosition().below(i);
                if (!this.level().getBlockState(checkPos).isAir()) {
                    groundY = checkPos.getY() + 1.0D;
                    break;
                }
            }

            // Hauteur cible : exactement 1.5 bloc au-dessus de ce sol !
            double targetHoverY = groundY + 1.5D;
            double diff = targetHoverY - this.getY();

            // S'il est trop bas, diff est positif (il monte)
            // S'il est trop haut, diff est négatif (il descend)
            net.minecraft.world.phys.Vec3 currentMotion = this.getDeltaMovement();
            double speedY = net.minecraft.util.Mth.clamp(diff * 0.1D, -0.06D, 0.06D);

            this.setDeltaMovement(currentMotion.x, speedY, currentMotion.z);
            this.hasImpulse = true;
        }
    }

    // methode de navigation
    @Override
    protected net.minecraft.world.entity.ai.navigation.PathNavigation createNavigation(Level level) {
        net.minecraft.world.entity.ai.navigation.FlyingPathNavigation nav =
                new net.minecraft.world.entity.ai.navigation.FlyingPathNavigation(this, level);
        nav.setCanOpenDoors(false);
        nav.setCanFloat(true);
        return nav;
    }

    // LE CERVEAU
    @Override
    protected void registerGoals() {
        // Priorité 0 : Ne pas couler si on est dans l'eau
        this.goalSelector.addGoal(0, new FloatGoal(this));

        // Priorité 1 : attaque a distance
        this.goalSelector.addGoal(1, new RangedAttackGoal(this, 1.2D, 60, 16.0F) {

            @Override
            // condition de tire (que si la cible existe et qu'elle est à plus de 4 blocs (16.0 en distance))
            public boolean canUse() {
                LivingEntity target = MournerEntity.this.getTarget();
                return super.canUse() && target != null && MournerEntity.this.distanceToSqr(target) >= 16.0D;
            }

            @Override
            // Si le joueur s'approche à moins de 4 blocs, on arrête l'attaque a distance
            public boolean canContinueToUse() {
                LivingEntity target = MournerEntity.this.getTarget();
                return super.canContinueToUse() && target != null && MournerEntity.this.distanceToSqr(target) >= 16.0D;
            }
        });

        // Priorité 2 : Corps-à-corps si le joueur est collé à lui
        this.goalSelector.addGoal(2, new MeleeAttackGoal(this, 2.5D, false));
        this.targetSelector.addGoal(1, new HurtByTargetGoal(this));

        // Priorité 3 : S'enfuit si un joueur approche à moins de 6 blocs (quand il est calme)
        this.goalSelector.addGoal(3, new AvoidEntityGoal<>(this, Player.class, 6.0F, 1.0D, 1.2D));

        // Priorité 4 : Se balader au hasard
        this.goalSelector.addGoal(4, new net.minecraft.world.entity.ai.goal.WaterAvoidingRandomFlyingGoal(this, 1.0D));

        // Priorité 5 : Regarder le joueur
        this.goalSelector.addGoal(5, new LookAtPlayerGoal(this, Player.class, 8.0F));

        // Priorité 6 : Regarder autour
        this.goalSelector.addGoal(6, new RandomLookAroundGoal(this));
    }

    // L'attaque a distance
    @Override
    public void performRangedAttack(LivingEntity target, float distanceFactor) {
        if (!this.level().isClientSide) {
            // Flamme Gauche (Part vers l'axe X)
            MournerFireball fireballLeft = new MournerFireball(this.level(), this, target, Direction.Axis.X);
            fireballLeft.setPos(this.getX() - 0.8D, this.getY() + 0.5D, this.getZ());
            this.level().addFreshEntity(fireballLeft);

            // Flamme Droite (Part vers l'axe Z)
            MournerFireball fireballRight = new MournerFireball(this.level(), this, target, Direction.Axis.Z);
            fireballRight.setPos(this.getX() + 0.8D, this.getY() + 0.5D, this.getZ());
            this.level().addFreshEntity(fireballRight);

            // Flamme Haute (Part vers le ciel, axe Y)
            MournerFireball fireballTop = new MournerFireball(this.level(), this, target, Direction.Axis.Y);
            fireballTop.setPos(this.getX(), this.getY() + 1.2D, this.getZ());
            this.level().addFreshEntity(fireballTop);

            // Son de tir
            this.playSound(SoundEvents.BLAZE_SHOOT, 1.0F, 1.5F);
        }
    }

    // mob stats
    public static AttributeSupplier.Builder createAttributes() {
        return Monster.createMonsterAttributes()
                .add(Attributes.MAX_HEALTH, 20.0D)
                .add(Attributes.MOVEMENT_SPEED, 0.2D)
                .add(Attributes.ATTACK_DAMAGE, 4.0D)
                .add(Attributes.KNOCKBACK_RESISTANCE, 0.5D)
                .add(Attributes.FLYING_SPEED, 0.2D);
    }
}