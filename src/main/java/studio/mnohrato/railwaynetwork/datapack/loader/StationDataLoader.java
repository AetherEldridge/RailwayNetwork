package studio.mnohrato.railwaynetwork.datapack.loader;

import com.google.gson.Gson;
import com.google.gson.JsonElement;
import com.mojang.serialization.JsonOps;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.resources.ResourceManager;
import net.minecraft.server.packs.resources.SimpleJsonResourceReloadListener;
import net.minecraft.util.profiling.ProfilerFiller;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.station.StationLayout;

import java.util.HashMap;
import java.util.Map;

public class StationDataLoader extends SimpleJsonResourceReloadListener
{
	public static final String DIRECTORY = "railwaynetwork/stations";
	public static final Map< ResourceLocation, StationLayout > DATA = new HashMap<>( );
	
	public StationDataLoader( )
	{
		super( new Gson( ), DIRECTORY );
	}
	
	@Override
	protected void apply( @NotNull Map< ResourceLocation, JsonElement > objects, @NotNull ResourceManager resourceManager, @NotNull ProfilerFiller profiler )
	{
		DATA.clear( );
		for( Map.Entry< ResourceLocation, JsonElement > entry : objects.entrySet( ) )
		{
			RailwayNetwork.LOGGER.info( "Loading {}", entry.getKey( ) );
			DATA.put( entry.getKey( ), StationLayout.CODEC.parse( JsonOps.INSTANCE, entry.getValue( ) ).getOrThrow( true, string -> { } ) );
		}
	}
}