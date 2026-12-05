package com.codedex.soulmod.blockentity;

import com.codedex.soulmod.block.SoulCompressorBlock;
import com.codedex.soulmod.item.ModItems;
import com.codedex.soulmod.menu.SoulCompressorMenu;
import net.minecraft.core.BlockPos;
import net.minecraft.core.Direction;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.network.chat.Component;
import net.minecraft.world.MenuProvider;
import net.minecraft.world.entity.player.Inventory;
import net.minecraft.world.entity.player.Player;
import net.minecraft.world.inventory.AbstractContainerMenu;
import net.minecraft.world.inventory.ContainerData;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import net.minecraftforge.common.capabilities.Capability;
import net.minecraftforge.common.capabilities.ForgeCapabilities;
import net.minecraftforge.common.util.LazyOptional;
import net.minecraftforge.items.IItemHandler;
import net.minecraftforge.items.ItemStackHandler;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;

public class SoulCompressorBlockEntity extends BlockEntity implements MenuProvider {
    private final ItemStackHandler itemHandler = new ItemStackHandler(3) {
        @Override
        protected void onContentsChanged(int slot) {
            setChanged();
        }
    };

    private LazyOptional<IItemHandler> lazyItemHandler = LazyOptional.empty();

    // Variables de progression (La flèche)
    private int progress = 0;
    private int maxProgress = 75;

    // Variables de Fuel (Le fantôme)
    private int litTime = 0;
    private int maxLitTime = 0;

    protected final ContainerData data;

    public SoulCompressorBlockEntity(BlockPos pos, BlockState state) {
        super(ModBlockEntities.SOUL_COMPRESSOR_BE.get(), pos, state);
        this.data = new ContainerData() {
            @Override
            public int get(int index) {
                return switch (index) {
                    case 0 -> SoulCompressorBlockEntity.this.progress;
                    case 1 -> SoulCompressorBlockEntity.this.maxProgress;
                    case 2 -> SoulCompressorBlockEntity.this.litTime;
                    case 3 -> SoulCompressorBlockEntity.this.maxLitTime;
                    default -> 0;
                };
            }

            @Override
            public void set(int index, int value) {
                switch (index) {
                    case 0 -> SoulCompressorBlockEntity.this.progress = value;
                    case 1 -> SoulCompressorBlockEntity.this.maxProgress = value;
                    case 2 -> SoulCompressorBlockEntity.this.litTime = value;
                    case 3 -> SoulCompressorBlockEntity.this.maxLitTime = value;
                }
            }

            @Override
            public int getCount() {
                return 4;
            }
        };
    }

    // --- INTERFACE MENU ---

    @Override
    public Component getDisplayName() {
        return Component.literal("Soul Compressor");
    }

    @Nullable
    @Override
    public AbstractContainerMenu createMenu(int pContainerId, Inventory pPlayerInventory, Player pPlayer) {
        return new SoulCompressorMenu(pContainerId, pPlayerInventory, this, this.data);
    }

    // --- LOGIQUE FUEL ET CARBURANT ---

    // 1. Vérifie si l'item posé est un carburant autorisé
    private boolean isFuel(ItemStack stack) {
        return stack.is(Items.GHAST_TEAR) || stack.is(ModItems.GLOOMY_RUNE.get());
    }

    // 2. Détermine la puissance du carburant en ticks
    private int getFuelDuration(ItemStack stack) {
        if (stack.is(ModItems.GLOOMY_RUNE.get())) {
            return 4000; // Gloomy Rune = Super-carburant (plus de 3 minutes !)
        } else if (stack.is(Items.GHAST_TEAR)) {
            return 1600; // Larme de Ghast = Carburant standard (1 min 20s)
        }
        return 0;
    }

    private boolean isBurning() {
        return this.litTime > 0;
    }

    // --- BOUCLE PRINCIPALE (TICK) ---

    public void tick(Level pLevel, BlockPos pPos, BlockState pState) {
        if (pLevel.isClientSide()) return;

        boolean dirty = false;
        if (this.isBurning()) {
            this.litTime--;
            dirty = true;
        }

        ItemStack fuelStack = this.itemHandler.getStackInSlot(1);

        // Si on brûle déjà OU si on a un carburant valide + du sable
        if (this.isBurning() || (isFuel(fuelStack) && hasSoulInput())) {

            // Si le moteur est éteint mais qu'on peut allumer -> On consomme 1 carburant !
            if (!this.isBurning() && hasRecipe() && isFuel(fuelStack)) {
                this.litTime = getFuelDuration(fuelStack); // 4000 ou 1600 ticks selon l'item
                this.maxLitTime = this.litTime;
                fuelStack.shrink(1);
                dirty = true;
            }

            // Si la machine brûle et qu'on a du sable -> Le craft progresse
            if (this.isBurning() && hasRecipe()) {
                this.progress++;
                if (this.progress >= this.maxProgress) {
                    craftItem();
                    this.progress = 0;
                }
                dirty = true;
            } else {
                this.progress = 0;
            }
        }

        // Met à jour l'apparence 3D (LIT) et la lumière
        if (pState.getValue(SoulCompressorBlock.LIT) != this.isBurning()) {
            pLevel.setBlock(pPos, pState.setValue(SoulCompressorBlock.LIT, this.isBurning()), 3);
            dirty = true;
        }

        if (dirty) {
            setChanged(pLevel, pPos, pState);
        }
    }

    private boolean hasSoulInput() {
        ItemStack input = itemHandler.getStackInSlot(0);
        return (input.is(Items.SOUL_SAND) || input.is(Items.SOUL_SOIL)) && input.getCount() >= 1;
    }

    private boolean hasRecipe() {
        boolean hasInput = hasSoulInput();
        ItemStack outputSlot = itemHandler.getStackInSlot(2);
        boolean canOutput = outputSlot.isEmpty() ||
                (outputSlot.is(ModItems.SOUL_DUST.get()) && outputSlot.getCount() < outputSlot.getMaxStackSize());

        return hasInput && canOutput;
    }

    private void craftItem() {
        this.itemHandler.extractItem(0, 1, false);

        // Lancer de dé RNG (25% de chance)
        if (this.level.random.nextFloat() <= 0.25f) {
            this.itemHandler.setStackInSlot(2, new ItemStack(ModItems.SOUL_DUST.get(),
                    this.itemHandler.getStackInSlot(2).getCount() + 1));

            this.level.playLocalSound(this.worldPosition.getX(), this.worldPosition.getY(), this.worldPosition.getZ(),
                    net.minecraft.sounds.SoundEvents.AMETHYST_BLOCK_CHIME,
                    net.minecraft.sounds.SoundSource.BLOCKS, 1.0F, 1.0F, false);
        } else {
            this.level.playLocalSound(this.worldPosition.getX(), this.worldPosition.getY(), this.worldPosition.getZ(),
                    net.minecraft.sounds.SoundEvents.FIRE_EXTINGUISH,
                    net.minecraft.sounds.SoundSource.BLOCKS, 0.5F, 1.0F, false);
        }
    }

    // --- SAUVEGARDE ET BOILERPLATE ---

    @Override
    protected void saveAdditional(CompoundTag nbt, HolderLookup.Provider registries) {
        super.saveAdditional(nbt, registries);
        nbt.put("inventory", itemHandler.serializeNBT(registries));
        nbt.putInt("progress", progress);
        nbt.putInt("litTime", litTime);
        nbt.putInt("maxLitTime", maxLitTime);
    }

    @Override
    protected void loadAdditional(CompoundTag nbt, HolderLookup.Provider registries) {
        super.loadAdditional(nbt, registries);
        if (nbt.contains("inventory")) {
            itemHandler.deserializeNBT(registries, nbt.getCompound("inventory"));
        }
        progress = nbt.getInt("progress");
        litTime = nbt.getInt("litTime");
        maxLitTime = nbt.getInt("maxLitTime");
    }

    @Override
    public @NotNull <T> LazyOptional<T> getCapability(@NotNull Capability<T> cap, @Nullable Direction side) {
        if (cap == ForgeCapabilities.ITEM_HANDLER) return lazyItemHandler.cast();
        return super.getCapability(cap, side);
    }

    @Override
    public void onLoad() {
        super.onLoad();
        lazyItemHandler = LazyOptional.of(() -> itemHandler);
    }

    @Override
    public void invalidateCaps() {
        super.invalidateCaps();
        lazyItemHandler.invalidate();
    }

    public ContainerData getContainerData() {
        return this.data;
    }
}