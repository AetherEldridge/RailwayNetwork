package studio.mnohrato.railwaynetwork.config;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.common.ForgeConfigSpec;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.fml.event.config.ModConfigEvent;
import studio.mnohrato.railwaynetwork.RailwayNetwork;

import java.util.HashMap;

@Mod.EventBusSubscriber(
	modid = RailwayNetwork.MOD_ID,
	bus = Mod.EventBusSubscriber.Bus.MOD
)
public class ForgeTOMLConfig
{
	private static final ForgeConfigSpec.Builder BD = new ForgeConfigSpec.Builder( );
	private static final ForgeConfigSpec SPEC = BD.build( );
	
	public static ForgeConfigSpec spec( )
	{
		return SPEC;
	}
	
	@SubscribeEvent
	public static void onLoad( ModConfigEvent event )
	{
	}
}
