package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import org.jetbrains.annotations.NotNull;

import java.util.*;

/// Describes which track gauges may be placed inside a station body.
///
/// The matrix has the same local `x`/`z` footprint as a station
/// layout. Every non-blank character is looked up in `gaugePalette`; the
/// resulting list is the set of gauges that the placement layer may choose from
/// at that cell. It is an eligibility mask, not a complete track topology: one
/// cell receives at most one actual track, and the station planner still has to
/// derive straight lanes and their switches.
///
/// All internal tracks are currently assumed to lie in one horizontal plane
/// identified by [#railY()]. The switches outside the station body and the
/// main-line exits are generated separately and are not stored here.
public record StationTrackRules( int railY, List< String > rows, Map< Character, List< TrackGauge > > gaugePalette )
{
	private record Raw( int railY, List< String > rows, Map< String, List< TrackGauge > > gauges )
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance.group(
			Codec.intRange( 0, Integer.MAX_VALUE ).fieldOf( "rail_y" ).forGetter( Raw::railY ),
			Codec.STRING.listOf( ).fieldOf( "rows" ).forGetter( Raw::rows ),
			Codec.unboundedMap( Codec.STRING, TrackGauge.CODEC.listOf( ) ).fieldOf( "gauges" ).forGetter( Raw::gauges )
		).apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationTrackRules > CODEC = Raw.CODEC.flatXmap( StationTrackRules::fromRaw, rules -> DataResult.success( rules.toRaw( ) ) );
	
	public StationTrackRules
	{
		rows = List.copyOf( rows );
		Map< Character, List< TrackGauge > > copy = new LinkedHashMap<>( );
		gaugePalette.forEach( ( character, gauges ) -> copy.put( character, List.copyOf( gauges ) ) );
		gaugePalette = Collections.unmodifiableMap( copy );
	}
	
	public int width( )
	{
		if( rows.isEmpty( ) ) return 0;
		return rows.get( 0 ).length( );
	}
	
	public int depth( )
	{
		return rows.size( );
	}
	
	/// @return the gauges allowed at local `(x, z)`, or empty for a blank cell
	public Optional< List< TrackGauge > > gaugesAt( int x, int z )
	{
		if( x < 0 || x >= width( ) || z < 0 || z >= depth( ) ) return Optional.empty( );
		return Optional.ofNullable( gaugePalette.get( rows.get( z ).charAt( x ) ) );
	}
	
	public boolean hasTrackAt( int x, int z )
	{
		return gaugesAt( x, z ).isPresent( );
	}
	
	private static DataResult< StationTrackRules > fromRaw( @NotNull Raw raw )
	{
		if( raw.rows( ).isEmpty( ) ) return buildError( "Station track rules must contain at least one row" );
		
		int width = raw.rows( ).get( 0 ).length( );
		if( width <= 0 ) return buildError( "Station track rule rows must not be empty" );
		
		for( int z = 0; z < raw.rows( ).size( ); z++ )
			if( raw.rows( ).get( z ).length( ) != width ) return buildError( "Station track rule row %d has %d characters; expected %d", z, raw.rows( ).get( z ).length( ), width );
		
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
		
		boolean hasTrack = false;
		for( int z = 0; z < raw.rows( ).size( ); z++ )
		{
			String row = raw.rows( ).get( z );
			for( int x = 0; x < row.length( ); x++ )
			{
				char character = row.charAt( x );
				if( character == StationPalette.EMPTY ) continue;
				if( !gaugePalette.containsKey( character ) ) return buildError( "Station track rule at x=%d, z=%d uses '%s' which is not in the gauge palette", x, z, character );
				hasTrack = true;
			}
		}
		
		if( !hasTrack ) return buildError( "Station track rules must contain at least one track cell" );
		
		return DataResult.success( new StationTrackRules( raw.railY( ), raw.rows( ), gaugePalette ) );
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
		return new Raw( railY, rows, gauges );
	}
}
