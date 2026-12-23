package studio.mnohrato.railwaynetwork.datapack;

import net.minecraft.core.Registry;
import net.minecraft.resources.ResourceKey;
import net.minecraftforge.event.AddReloadListenerEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.registries.DataPackRegistryEvent;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.datapack.loader.StationDataLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPaletteLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationTrackRuleLoader;
import studio.mnohrato.railwaynetwork.station.StationLayout;
import studio.mnohrato.railwaynetwork.station.StationPalette;
import studio.mnohrato.railwaynetwork.station.StationTrackRules;

@Mod.EventBusSubscriber(
	modid = RailwayNetwork.MOD_ID,
	bus = Mod.EventBusSubscriber.Bus.MOD
)
public class DataPackRegistryHandler
{
	public static final ResourceKey< Registry< StationLayout > > STATIONS = RailwayNetwork.rk( "stations" );
	public static final ResourceKey< Registry< StationPalette > > STATION_PALETTES = RailwayNetwork.rk( "palettes" );
	public static final ResourceKey< Registry< StationTrackRules > > TRACK_RULES = RailwayNetwork.rk( "track_rules" );
	
	@SubscribeEvent
	public static void onNewRegistry( @NotNull DataPackRegistryEvent.NewRegistry event )
	{
		event.dataPackRegistry( STATIONS, StationLayout.CODEC, StationLayout.CODEC );
		event.dataPackRegistry( STATION_PALETTES, StationPalette.CODEC, StationPalette.CODEC );
		event.dataPackRegistry( TRACK_RULES, StationTrackRules.CODEC, StationTrackRules.CODEC );
	}
	
	@SubscribeEvent
	public static void onAddReloadListener( @NotNull AddReloadListenerEvent event )
	{
		event.addListener( new StationDataLoader( ) );
		event.addListener( new StationPaletteLoader( ) );
		event.addListener( new StationTrackRuleLoader( ) );
	}
}