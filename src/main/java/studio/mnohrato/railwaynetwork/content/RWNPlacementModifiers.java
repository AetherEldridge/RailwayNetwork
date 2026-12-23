package studio.mnohrato.railwaynetwork.content;

import net.minecraft.core.registries.Registries;
import net.minecraft.world.level.levelgen.placement.PlacementModifierType;
import net.minecraftforge.registries.DeferredRegister;
import studio.mnohrato.railwaynetwork.RailwayNetwork;

public class RWNPlacementModifiers
{
	public static final DeferredRegister< PlacementModifierType< ? > > PLACEMENT_MODIFIERS = RailwayNetwork.dr( Registries.PLACEMENT_MODIFIER_TYPE );
}
