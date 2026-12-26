package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.HashSet;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.Set;

/// Describes which track cells of a station can be connected from outside.
///
/// Track rules are an interface, not an inventory of every track in the
/// station. The station's internal track blocks are normal [StationPart] layer
/// content and are placed together with the station. These rules only list the
/// track cells on the station boundary, grouped by gauge, together with the
/// track shape and the route-planning straightness weight.
///
/// A rule file is a JSON object whose keys are [TrackGauge] serialized names:
///
/// ```json
/// {
///   "standard": [
///     { "pos": [0, 1, 3], "shape": "xo", "straightness": 0 }
///   ]
/// }
/// ```
///
/// A position may occur only once across all gauges. Whether the block at a
/// position really is a track, and whether its state matches `shape`, is left
/// to the station designer; the data layer deliberately does not depend on
/// Create's track classes.
public record StationTrackRules( Map< TrackGauge, List< StationTrackEndpoint > > endpoints )
{
	private static final Codec< Map< String, List< StationTrackEndpoint > > > RAW_CODEC =
		Codec.unboundedMap( Codec.STRING, StationTrackEndpoint.CODEC.listOf( ) );
	
	public static final Codec< StationTrackRules > CODEC = RAW_CODEC.flatXmap( StationTrackRules::fromRaw, StationTrackRules::toRaw );
	
	public StationTrackRules
	{
		Map< TrackGauge, List< StationTrackEndpoint > > copy = new LinkedHashMap<>( );
		endpoints.forEach( ( gauge, list ) -> copy.put( gauge, List.copyOf( list ) ) );
		endpoints = Collections.unmodifiableMap( copy );
	}
	
	private static DataResult< StationTrackRules > fromRaw( @NotNull Map< String, List< StationTrackEndpoint > > raw )
	{
		if( raw.isEmpty( ) ) return buildError( "Station track rules must define at least one connectable track endpoint" );
		
		Map< TrackGauge, List< StationTrackEndpoint > > endpoints = new LinkedHashMap<>( );
		Set< BlockPos > positions = new HashSet<>( );
		for( Map.Entry< String, List< StationTrackEndpoint > > entry : raw.entrySet( ) )
		{
			String gaugeName = entry.getKey( );
			Optional< TrackGauge > gauge = TrackGauge.byName( gaugeName );
			if( gauge.isEmpty( ) ) return buildError( "Unknown station track gauge '%s'", gaugeName );
			
			List< StationTrackEndpoint > list = entry.getValue( );
			if( list.isEmpty( ) ) return buildError( "Station track gauge '%s' must list at least one connectable track endpoint", gaugeName );
			
			List< StationTrackEndpoint > unique = new ArrayList<>( list.size( ) );
			for( StationTrackEndpoint endpoint : list )
			{
				BlockPos pos = endpoint.pos( );
				if( !positions.add( pos ) )
				{
					return buildError(
						"Station track rule position (%d, %d, %d) is listed more than once",
						pos.getX( ),
						pos.getY( ),
						pos.getZ( )
					);
				}
				unique.add( endpoint );
			}
			endpoints.put( gauge.get( ), List.copyOf( unique ) );
		}
		
		return DataResult.success( new StationTrackRules( endpoints ) );
	}
	
	private static DataResult< Map< String, List< StationTrackEndpoint > > > toRaw( @NotNull StationTrackRules rules )
	{
		Map< String, List< StationTrackEndpoint > > raw = new LinkedHashMap<>( );
		rules.endpoints( ).forEach( ( gauge, list ) -> raw.put( gauge.getSerializedName( ), list ) );
		return DataResult.success( raw );
	}
	
	@NotNull
	private static DataResult< StationTrackRules > buildError( String message, Object... objs )
	{
		return DataResult.error( ( ) -> message.formatted( objs ) );
	}
}
