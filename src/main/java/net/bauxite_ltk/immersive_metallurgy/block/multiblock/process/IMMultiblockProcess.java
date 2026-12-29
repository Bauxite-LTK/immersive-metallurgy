package net.bauxite_ltk.immersive_metallurgy.block.multiblock.process;

import blusunrize.immersiveengineering.api.crafting.MultiblockRecipe;
import blusunrize.immersiveengineering.api.multiblocks.blocks.env.IMultiblockLevel;
import net.minecraft.core.HolderLookup;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.util.Mth;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.crafting.RecipeHolder;
import net.minecraft.world.level.Level;
import net.neoforged.neoforge.fluids.FluidStack;
import org.openjdk.nashorn.internal.runtime.regexp.joni.exception.ValueException;

import javax.annotation.Nullable;
import java.util.List;
import java.util.function.BiFunction;

public abstract class IMMultiblockProcess<R extends MultiblockRecipe, CTX extends IMProcessContext<R>>
{
    private final ResourceLocation recipeId;
    private final BiFunction<Level, ResourceLocation, R> getRecipe;
    public int processTick;
    private IMMultiblockProcess.LevelDependentData<R> levelData;
    public boolean clearProcess = false;
    private int extractedEnergy = 0;

    private int accelerateTickRate = -1;

    public IMMultiblockProcess(ResourceLocation recipeId, BiFunction<Level, ResourceLocation, R> getRecipe)
    {
        this.recipeId = recipeId;
        this.getRecipe = getRecipe;
        this.processTick = 0;
    }

    public IMMultiblockProcess(RecipeHolder<R> recipe)
    {
        this.recipeId = recipe.id();
        this.getRecipe = ($, $1) -> {
            throw new RuntimeException("A process initialized with a recipe should never query recipes");
        };
        this.processTick = 0;
        populateLevelData(recipe.value());
    }

    public IMMultiblockProcess(
            BiFunction<Level, ResourceLocation, R> getRecipe, CompoundTag data
    )
    {
        this(ResourceLocation.parse(data.getString("recipe")), getRecipe);
        this.processTick = data.getInt("process_processTick");
    }

    protected List<ItemStack> getRecipeItemOutputs(Level level, CTX context)
    {
        R recipe = getLevelData(level).recipe;
        if(recipe==null)
            return List.of();
        return recipe.getActualItemOutputs();
    }

    protected List<FluidStack> getRecipeFluidOutputs(Level level)
    {
        R recipe = getLevelData(level).recipe;
        if(recipe==null)
            return List.of();
        return recipe.getActualFluidOutputs();
    }

    public boolean canProcess(CTX context, Level level)
    {
        IMMultiblockProcess.LevelDependentData<R> levelData = getLevelData(level);
        if(levelData.recipe==null)
            return true;
        if(context.getEnergy().extractEnergy(levelData.energyPerTick, true)==levelData.energyPerTick)
        {
            List<ItemStack> outputs = getRecipeItemOutputs(level, context);
            if(outputs!=null)
                for(ItemStack output : outputs)
                    if(!output.isEmpty()&&!canOutputItem(context, output))
                        return false;
            List<FluidStack> fluidOutputs = levelData.recipe.getFluidOutputs();
            if(fluidOutputs!=null)
                for(FluidStack output : fluidOutputs)
                    if(!canOutputFluid(context, output))
                        return false;
            return context.additionalCanProcessCheck(this, level);
        }
        return false;
    }

    // if a recipe cost 10 ticks, then valid ticks are 0-9.
    public void doProcessTick(CTX context, IMultiblockLevel level)
    {
        final Level rawLevel = level.getRawLevel();
        IMMultiblockProcess.LevelDependentData<R> levelData = getLevelData(rawLevel);
        if(levelData.recipe==null)
        {
            this.clearProcess = true;
            return;
        }
        // perform initial tick

        int shouldExtract = this.levelData.getEnergyShouldExtractInTick(processTick);
        context.getEnergy().extractEnergy(shouldExtract, false);
        this.processTick += 1;

        // initialize if not yet happened
        if(accelerateTickRate < 0)
            accelerateTickRate = levelData.recipe.getMultipleProcessTicks() + 1;

        // accelerateTickRate = 1 ---> normal speed
        // accelerateTickRate = n > 1 ---> speed up by n
        if(accelerateTickRate >= 1)
        {
            int averageInsertion = context.getEnergy().getAverageInsertion();
            int averageExtraction = context.getEnergy().getAverageExtraction();
            if(averageInsertion < averageExtraction)
                // if energy input cannot support acceleration, then speed down.
                accelerateTickRate = Math.max(1, accelerateTickRate - 1);
            else if(averageInsertion > averageExtraction)
                // if energy input is surplus, then speed up.
                accelerateTickRate = Math.min(levelData.recipe.getMultipleProcessTicks() + 1, accelerateTickRate + 1);

            int additionalProgressTicks = Math.min(
                    Math.min(
                            accelerateTickRate - 1,
                            levelData.maxTicks-this.processTick // ticks remaining in the recipe
                    ),
                    Mth.floor(Math.min(
                            averageInsertion / levelData.getEnergyPerTickDecimal(), // max ticks possible with current insertion
                            context.getEnergy().getEnergyStored() / levelData.getEnergyPerTickDecimal() // max ticks possible with current stored power
                    ))
            );
            if(additionalProgressTicks > 0)
            {
                int extraExtract = levelData.getEnergyShouldExtractInTick(this.processTick, this.processTick + additionalProgressTicks);
                context.getEnergy().extractEnergy(extraExtract, false);
                this.processTick += additionalProgressTicks;
            }
        }

        if(this.processTick >= levelData.maxTicks)
            this.processFinish(context, level);
    }

    protected void processFinish(CTX context, IMultiblockLevel level)
    {
        final Level rawLevel = level.getRawLevel();
        List<ItemStack> outputs = getRecipeItemOutputs(rawLevel, context);
        if(outputs!=null)
            for(ItemStack output : outputs)
                outputItem(context, output, level);
        List<FluidStack> fluidOutputs = getRecipeFluidOutputs(rawLevel);
        if(fluidOutputs!=null)
            for(FluidStack output : fluidOutputs)
                outputFluid(context, output);

        context.onProcessFinish(this, level.getRawLevel());
        this.clearProcess = true;
    }

    public abstract void writeExtraDataToNBT(CompoundTag nbt, HolderLookup.Provider provider);

    protected abstract boolean canOutputItem(CTX context, ItemStack output);

    protected abstract boolean canOutputFluid(CTX context, FluidStack output);

    protected abstract void outputItem(CTX context, ItemStack output, IMultiblockLevel level);

    protected abstract void outputFluid(CTX context, FluidStack output);

    protected IMMultiblockProcess.LevelDependentData<R> getLevelData(Level level)
    {
        if(levelData==null)
            populateLevelData(getRecipe.apply(level, recipeId));
        return levelData;
    }

    private void populateLevelData(R recipe)
    {
        if(recipe!=null)
        {
            int maxTicks = recipe.getTotalProcessTime();
            int energyPerTick = recipe.getTotalProcessEnergy()/maxTicks;
            float partialTick = (float)recipe.getTotalProcessEnergy()/maxTicks - energyPerTick;
            this.levelData = new IMMultiblockProcess.LevelDependentData<>(recipe, maxTicks, energyPerTick, recipe.getTotalProcessEnergy(), partialTick);
        }
        else
            this.levelData = new IMMultiblockProcess.LevelDependentData<>(null, 20, 0,0,0);
    }

    public ResourceLocation getRecipeId()
    {
        return recipeId;
    }

    public int getMaxTicks(Level level)
    {
        return getLevelData(level).maxTicks;
    }

    @Nullable
    public R getRecipe(Level level)
    {
        return getLevelData(level).recipe;
    }

    protected record LevelDependentData<R extends MultiblockRecipe>(@Nullable R recipe, int maxTicks, int energyPerTick, int totalEnergy, float partialTick)
    {
        public float getEnergyPerTickDecimal(){
            return energyPerTick + partialTick;
        }

        // if a recipe cost 10 ticks, then valid ticks are 0-9.
        public int getEnergyShouldExtractTotal(int currentTick){
            if(currentTick < 0 || currentTick >= maxTicks)
                throw new ValueException(String.format("%d not valid in 0 to %d", currentTick, maxTicks-1));
            return Mth.ceil(totalEnergy * (currentTick/(float)(maxTicks-1)));
        }

        public int getEnergyShouldExtractInTick(int start, int end){
            if(start == 0) return getEnergyShouldExtractTotal(end);
            else return getEnergyShouldExtractTotal(end) - getEnergyShouldExtractTotal(start-1);
        }

        public int getEnergyShouldExtractInTick(int curTick){
            if(curTick == 0) return getEnergyShouldExtractTotal(0);
            else return getEnergyShouldExtractTotal(curTick) - getEnergyShouldExtractTotal(curTick-1);
        }
    }
}
