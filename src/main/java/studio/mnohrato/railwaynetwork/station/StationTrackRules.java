package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Describes where and with which gauges tracks may be placed in a station.
///
/// The footprint and per-cell eligibility mask live in the individual
/// [StationPart]s: their `tracks` field is a 16 by 16 matrix whose characters
/// are looked up in [#gaugePalette()]. This resource only stores the
/// station-wide rail plane and the gauge palette, so it stays small no matter
/// how many chunks the station spans.
///
/// All internal tracks are currently assumed to lie in one horizontal plane
/// identified by [#railY()]. The switches outside the station body and the
/// main-line exits are generated separately and are not stored here.
public record StationTrackRules( int railY, Map< Character, List< TrackGauge > > gaugePalette )
{
	private record Raw( int railY, Map< String, List< TrackGauge > > gauges )
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance.group(
			Codec.intRange( 0, Integer.MAX_VALUE ).fieldOf( "rail_y" ).forGetter( Raw::railY ),
			Codec.unboundedMap( Codec.STRING, TrackGauge.CODEC.listOf( ) ).fieldOf( "gauges" ).forGetter( Raw::gauges )
		).apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationTrackRules > CODEC = Raw.CODEC.flatXmap( StationTrackRules::fromRaw, rules -> DataResult.success( rules.toRaw( ) ) );
	
	public StationTrackRules
	{
		Map< Character, List< TrackGauge > > copy = new LinkedHashMap<>( );
		gaugePalette.forEach( ( character, gauges ) -> copy.put( character, List.copyOf( gauges ) ) );
		gaugePalette = Collections.unmodifiableMap( copy );
	}
	
	public boolean hasGauge( char character )
	{
		return gaugePalette.containsKey( character );
	}
	
	private static DataResult< StationTrackRules > fromRaw( @NotNull Raw raw )
	{
		if( raw.gauges( ).isEmpty( ) ) return buildError( "Station track rules must define a gauge palette" );
		
		Map< Character, List< TrackGauge > > gaugePalette = new LinkedHashMap<>( );
		for( Map.Entry< String, List< TrackGauge > > entry : raw.gauges( ).entrySet( ) )
		{
			DataResult< Character > character = StationPalette.parseCharacter( entry.getKey( ) );
			if( character.error( ).isPresent( ) ) return buildError( "Invalid station gauge palette key '%s': %s", entry.getKey( ), character.error( ).get( ).message( ) );
			
			char key = character.getOrThrow( false, message -> { } );
			if( Character.isWhitespace( key ) ) return buildError( "Whitespace cannot be used as a station gauge palette key: '%s'", entry.getKey( ) );
			
			List< TrackGauge > gauges = entry.getValue( );
			if( gauges.isEmpty( ) ) return buildError( "Station gauge palette entry '%s' must contain at least one gauge", entry.getKey( ) );
			
			List< TrackGauge > unique = new ArrayList<>( gauges.size( ) );
			for( TrackGauge gauge : gauges )
			{
				if( unique.contains( gauge ) ) return buildError( "Station gauge palette entry '%s' lists gauge '%s' more than once", entry.getKey( ), gauge.getSerializedName( ) );
				unique.add( gauge );
			}
			gaugePalette.put( key, List.copyOf( unique ) );
		}
		
		return DataResult.success( new StationTrackRules( raw.railY( ), gaugePalette ) );
	}
	
	@NotNull
	private static DataResult< StationTrackRules > buildError( String message, Object... objs )
	{
		return DataResult.error( ( ) -> message.formatted( objs ) );
	}
	
	@NotNull
	private Raw toRaw( )
	{
		Map< String, List< TrackGauge > > gauges = new LinkedHashMap<>( );
		for( Map.Entry< Character, List< TrackGauge > > entry : gaugePalette.entrySet( ) ) gauges.put( String.valueOf( entry.getKey( ) ), entry.getValue( ) );
		return new Raw( railY, gauges );
	}
}
