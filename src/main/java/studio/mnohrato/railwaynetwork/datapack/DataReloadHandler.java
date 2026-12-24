package studio.mnohrato.railwaynetwork.datapack;

import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.datapack.loader.StationDataLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPaletteLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPartLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationTrackRuleLoader;

@Mod.EventBusSubscriber(
	modid = RailwayNetwork.MOD_ID,
	bus = Mod.EventBusSubscriber.Bus.FORGE
)
public class DataReloadHandler
{
	@SubscribeEvent
	public static void onAddReloadListener( @NotNull AddReloadListenerEvent event )
	{
		event.addListener( new StationDataLoader( ) );
		event.addListener( new StationPartLoader( ) );
		event.addListener( new StationPaletteLoader( ) );
		event.addListener( new StationTrackRuleLoader( ) );
	}
}
