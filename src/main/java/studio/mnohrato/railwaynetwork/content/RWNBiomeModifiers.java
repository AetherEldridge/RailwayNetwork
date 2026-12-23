package studio.mnohrato.railwaynetwork.content;

import com.mojang.serialization.Codec;
import net.minecraft.core.HolderGetter;
import net.minecraft.core.registries.Registries;
import net.minecraft.data.worldgen.BootstapContext;
import net.minecraft.world.level.levelgen.placement.PlacedFeature;
import net.minecraftforge.common.world.BiomeModifier;
import net.minecraftforge.registries.DeferredRegister;
import net.minecraftforge.registries.ForgeRegistries;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.RailwayNetwork;

public class RWNBiomeModifiers
{
	public static final DeferredRegister< Codec< ? extends BiomeModifier > > BIOME_MODIFIERS = RailwayNetwork.dr( ForgeRegistries.Keys.BIOME_MODIFIER_SERIALIZERS );
	
	public static void biomeModifierBootstrap( @NotNull BootstapContext< BiomeModifier > context )
	{
	}
}
