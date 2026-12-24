package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.DataResult;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/// A resolved station template: layout, chunk parts, palette and track rules
/// for one station design.
///
/// The resource files can reference each other, so they are joined by the data
/// loader rather than by a single codec. The template id is the id of the
/// layout resource; the palette and rules must be the resources named by
/// [StationLayout#palette()] and [StationLayout#trackRules()], and every part
/// named by [StationLayout#parts()] is resolved into [StationTemplate#parts()].
public record StationTemplate(
	ResourceLocation id,
	StationLayout layout,
	StationPalette palette,
	StationTrackRules trackRules,
	List< List< StationPart > > parts
)
{
	public StationTemplate
	{
		List< List< StationPart > > copiedParts = new ArrayList<>( parts.size( ) );
		for( List< StationPart > column : parts ) copiedParts.add( List.copyOf( column ) );
		parts = List.copyOf( copiedParts );
	}
	
	/// @return the station width in blocks
	public int width( )
	{
		return layout.width( );
	}
	
	/// @return the station depth in blocks
	public int depth( )
	{
		return layout.depth( );
	}
	
	/// @return the station height in blocks
	public int height( )
	{
		return layout.height( );
	}
	
	/// @return the resolved part that occupies local chunk `(chunkX, chunkZ)`
	public Optional< StationPart > partAtChunk( int chunkX, int chunkZ )
	{
		if( chunkX < 0 || chunkX >= layout.chunkCountX( ) || chunkZ < 0 || chunkZ >= layout.chunkCountZ( ) ) return Optional.empty( );
		return Optional.ofNullable( parts.get( chunkX ).get( chunkZ ) );
	}
	
	/// @return the block character at station-local coordinates, or `' '` if
	/// the coordinates are outside the station
	public char at( int x, int y, int z )
	{
		if( x < 0 || x >= width( ) || y < 0 || y >= height( ) || z < 0 || z >= depth( ) ) return StationPalette.EMPTY;
		return parts.get( x / StationLayout.CHUNK_SIZE ).get( z / StationLayout.CHUNK_SIZE )
			.at( x % StationLayout.CHUNK_SIZE, y, z % StationLayout.CHUNK_SIZE );
	}
	
	/// @return the track mask character at station-local `(x, z)`, or `' '` if
	/// no part covers the coordinates or the part has no tracks
	public char trackAt( int x, int z )
	{
		if( x < 0 || x >= width( ) || z < 0 || z >= depth( ) ) return StationPalette.EMPTY;
		return parts.get( x / StationLayout.CHUNK_SIZE ).get( z / StationLayout.CHUNK_SIZE )
			.trackAt( x % StationLayout.CHUNK_SIZE, z % StationLayout.CHUNK_SIZE );
	}
	
	/// Checks the cross-resource invariants that cannot be enforced by any one
	/// of the resource codecs on its own.
	public DataResult< StationTemplate > validate( )
	{
		DataResult< StationLayout > layoutResult = layout.validate( );
		if( layoutResult.error( ).isPresent( ) ) return buildError( "Station layout '%s': %s", id, layoutResult.error( ).get( ).message( ) );
		
		if( trackRules.railY( ) < 0 ) return buildError( "Station track rules rail_y (%d) is negative", trackRules.railY( ) );
		if( trackRules.railY( ) >= layout.height( ) )
			return buildError( "Station track rules rail_y (%d) is outside layout height %d", trackRules.railY( ), layout.height( ) );
		
		if( parts.size( ) != layout.chunkCountX( ) )
			return buildError( "Station '%s' has %d resolved chunk columns; expected %d", id, parts.size( ), layout.chunkCountX( ) );
		
		for( Map.Entry< Character, List< WeightedBlockState > > entry : palette.palette( ).entrySet( ) )
		{
			if( Character.isWhitespace( entry.getKey( ) ) ) return buildError( "Station palette '%s' contains a whitespace key", id );
			if( entry.getValue( ).isEmpty( ) ) return buildError( "Station palette '%s' has an empty entry for '%s'", id, entry.getKey( ) );
		}
		
		boolean hasTrack = false;
		for( int chunkX = 0; chunkX < layout.chunkCountX( ); chunkX++ )
		{
			List< StationPart > column = parts.get( chunkX );
			if( column.size( ) != layout.chunkCountZ( ) )
			{
				String message = "Station '%s' chunk column %d has %d resolved parts; expected %d".formatted(
					id,
					chunkX,
					column.size( ),
					layout.chunkCountZ( )
				);
				return DataResult.error( ( ) -> message );
			}
			for( int chunkZ = 0; chunkZ < layout.chunkCountZ( ); chunkZ++ )
			{
				StationPart part = column.get( chunkZ );
				ResourceLocation partId = layout.parts( ).get( chunkX ).get( chunkZ );
				if( part == null ) return buildError( "Station '%s' has no resolved part for '%s'", id, partId );
				
				DataResult< StationPart > partResult = part.validate( );
				if( partResult.error( ).isPresent( ) )
					return buildError( "Station part '%s' of '%s': %s", partId, id, partResult.error( ).get( ).message( ) );
				
				if( part.height( ) != layout.height( ) )
					return buildError(
						"Station part '%s' of '%s' is %d blocks tall; expected %d",
						partId,
						id,
						part.height( ),
						layout.height( )
					);
				
				for( int y = 0; y < part.height( ); y++ )
				{
					for( int z = 0; z < StationLayout.CHUNK_SIZE; z++ )
					{
						for( int x = 0; x < StationLayout.CHUNK_SIZE; x++ )
						{
							char character = part.at( x, y, z );
							if( character == StationPalette.EMPTY ) continue;
							if( !palette.palette( ).containsKey( character ) )
							{
								String message = "Station layout '%s' uses '%s' in part '%s' at local x=%d, y=%d, z=%d but its palette does not define it".formatted(
									id,
									character,
									partId,
									x,
									y,
									z
								);
								return DataResult.error( ( ) -> message );
							}
						}
					}
				}
				
				for( int z = 0; z < StationLayout.CHUNK_SIZE; z++ )
				{
					for( int x = 0; x < StationLayout.CHUNK_SIZE; x++ )
					{
						char character = part.trackAt( x, z );
						if( character == StationPalette.EMPTY ) continue;
						if( !trackRules.hasGauge( character ) )
						{
							String message = "Station '%s' uses track rule '%s' in part '%s' at local x=%d, z=%d but its gauge palette does not define it".formatted(
								id,
								character,
								partId,
								x,
								z
							);
							return DataResult.error( ( ) -> message );
						}
						hasTrack = true;
					}
				}
			}
		}
		
		if( !hasTrack ) return buildError( "Station '%s' must contain at least one track cell", id );
		
		return DataResult.success( this );
	}
	
	@NotNull
	private static DataResult< StationTemplate > buildError( String message, Object... objs )
	{
		return DataResult.error( ( ) -> message.formatted( objs ) );
	}
}
