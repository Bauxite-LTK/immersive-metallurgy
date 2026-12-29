package net.bauxite_ltk.immersive_metallurgy.block.multiblock.process;

import blusunrize.immersiveengineering.api.crafting.MultiblockRecipe;
import blusunrize.immersiveengineering.api.energy.AveragingEnergyStorage;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.MultiblockProcess;
import blusunrize.immersiveengineering.common.blocks.multiblocks.process.ProcessContext;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import net.neoforged.neoforge.fluids.IFluidTank;
import net.neoforged.neoforge.items.IItemHandlerModifiable;
import net.neoforged.neoforge.items.wrapper.EmptyItemHandler;

public interface IMProcessContext<R extends MultiblockRecipe> {
    AveragingEnergyStorage getEnergy();

    default IItemHandlerModifiable getInventory()
    {
        return EMPTY_ITEM_HANDLER;
    }

    default IFluidTank[] getInternalTanks()
    {
        return EMPTY_TANKS;
    }

    default boolean additionalCanProcessCheck(IMMultiblockProcess<R, ?> process, Level level)
    {
        return true;
    }

    default void onProcessFinish(IMMultiblockProcess<R, ?> process, Level level)
    {
    }

    interface IMProcessContextInWorld<R extends MultiblockRecipe> extends IMProcessContext<R>
    {
        default void doProcessOutput(ItemStack result, IMultiblockLevel level)
        {
            throw new RuntimeException("Should be implemented in machines that output items!");
        }

        default void doProcessFluidOutput(FluidStack output)
        {
            throw new RuntimeException("Should be implemented in machines that output fluids!");
        }
    }

    interface IMProcessContextInMachine<R extends MultiblockRecipe> extends IMProcessContext<R>
    {
        default int[] getOutputTanks()
        {
            return EMPTY_INTS;
        }

        default int[] getOutputSlots()
        {
            return EMPTY_INTS;
        }
    }

    int[] EMPTY_INTS = {};
    IItemHandlerModifiable EMPTY_ITEM_HANDLER = new EmptyItemHandler();
    IFluidTank[] EMPTY_TANKS = {};
}
