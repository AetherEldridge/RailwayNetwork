package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.DataResult;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Map;

/// A resolved station template: layout, palette and track rules for one station
/// design.
///
/// The three JSON resources can reference each other, so they are joined by
/// the data loader rather than by a single codec. The template id is the id of
/// the layout resource; the palette and rules must be the resources named by
/// [StationLayout#palette()] and [StationLayout#trackRules()].
public record StationTemplate( ResourceLocation id, StationLayout layout, StationPalette palette, StationTrackRules trackRules )
{
	/// Checks the cross-resource invariants that cannot be enforced by any one of
	/// the three codecs on its own.
	public DataResult< StationTemplate > validate( )
	{
		DataResult< StationLayout > layoutResult = layout.validate( );
		if( layoutResult.error( ).isPresent( ) ) return buildError( "Station layout '%s': %s", id, layoutResult.error( ).get( ).message( ) );
		if( trackRules.railY( ) >= layout.height( ) )
			return buildError( "Station track rules rail_y (%d) is outside layout height %d", trackRules.railY( ), layout.height( ) );
		if( trackRules.width( ) != layout.width( ) || trackRules.depth( ) != layout.depth( ) )
			return buildError(
				"Station track rule footprint %dx%d does not match layout footprint %dx%d",
				trackRules.width( ),
				trackRules.depth( ),
				layout.width( ),
				layout.depth( )
			);
		
		for( Map.Entry< Character, List< WeightedBlockState > > entry : palette.palette( ).entrySet( ) )
		{
			if( Character.isWhitespace( entry.getKey( ) ) ) return buildError( "Station palette '%s' contains a whitespace key", id );
			if( entry.getValue( ).isEmpty( ) ) return buildError( "Station palette '%s' has an empty entry for '%s'", id, entry.getKey( ) );
		}
		
		for( int y = 0; y < layout.height( ); y++ )
		{
			for( int z = 0; z < layout.depth( ); z++ )
			{
				for( int x = 0; x < layout.width( ); x++ )
				{
					char character = layout.at( x, y, z );
					if( character == StationPalette.EMPTY ) continue;
					if( !palette.palette( ).containsKey( character ) )
						return buildError( "Station layout '%s' uses '%s' at x=%d, y=%d, z=%d but its palette does not define it", id, character, x, y, z );
				}
			}
		}
		
		for( int z = 0; z < trackRules.depth( ); z++ )
		{
			for( int x = 0; x < trackRules.width( ); x++ )
			{
				char character = trackRules.rows( ).get( z ).charAt( x );
				if( character == StationPalette.EMPTY ) continue;
				if( !trackRules.gaugePalette( ).containsKey( character ) )
					return buildError( "Station track rules '%s' use '%s' at x=%d, z=%d but their gauge palette does not define it", id, character, x, z );
			}
		}
		
		return DataResult.success( this );
	}
	
	@NotNull
	private static DataResult< StationTemplate > buildError( String message, Object... objs )
	{
		return DataResult.error( ( ) -> message.formatted( objs ) );
	}
}
