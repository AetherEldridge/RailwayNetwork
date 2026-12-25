package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Map;

/// One chunk-sized tile of a station.
///
/// A part is a 16x16 column that covers the full station height. Its
/// `layers` use the same local coordinates as the old whole-station matrix:
/// `x` runs west to east, `z` runs north to south and `y` upwards. The first
/// list entry is the lowest layer, each layer contains 16 rows and every row
/// contains 16 characters. The meaning of a character is defined by the
/// station palette.
///
/// Track blocks are deliberately not part of `layers`. The optional `tracks`
/// field is a 16 by 16 matrix indexed `[z][x]` whose non-blank characters are
/// looked up in the station's [StationTrackRules]. A part without tracks may
/// omit the field entirely.
///
/// Incomplete edge chunks produced by the NBT converter fill their unused
/// cells with a palette entry for `minecraft:structure_void` or
/// `minecraft:barrier`. They are ordinary palette characters here; the
/// placement layer can recognise those block states and treat them as
/// reserved cells.
public record StationPart( List< List< String > > layers, Map< BlockPos, String > nbts, List< String > tracks )
{
	private record Raw( List< List< String > > layers, Map< BlockPos, String > nbts, List< String > tracks )
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance.group(
			Codec.list( Codec.list( Codec.STRING ) ).fieldOf( "layers" ).forGetter( Raw::layers ),
			Codec.unboundedMap( BlockPos.CODEC, Codec.STRING ).optionalFieldOf( "nbts", Map.of( ) ).forGetter( Raw::nbts ),
			Codec.list( Codec.STRING ).optionalFieldOf( "tracks", List.of( ) ).forGetter( Raw::tracks )
		).apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationPart > CODEC = Raw.CODEC.flatXmap( StationPart::fromRaw, part -> DataResult.success( part.toRaw( ) ) );
	
	public StationPart
	{
		List< List< String > > copiedLayers = new ArrayList<>( layers.size( ) );
		for( List< String > layer : layers ) copiedLayers.add( List.copyOf( layer ) );
		layers = List.copyOf( copiedLayers );
		tracks = List.copyOf( tracks );
	}
	
	private static DataResult< StationPart > fromRaw( @NotNull Raw raw )
	{
		return new StationPart( raw.layers( ), raw.nbts( ), raw.tracks( ) ).validate( );
	}
	
	@NotNull
	private Raw toRaw( )
	{
		return new Raw( layers, nbts, tracks );
	}
	
	public int height( )
	{
		return layers.size( );
	}
	
	/// @return the character at part-local coordinates, or `' '` if the
	/// coordinates are outside the part
	public char at( int x, int y, int z )
	{
		if( x < 0 || x >= StationLayout.CHUNK_SIZE || y < 0 || y >= height( ) || z < 0 || z >= StationLayout.CHUNK_SIZE ) return StationPalette.EMPTY;
		return layers.get( y ).get( z ).charAt( x );
	}
	
	/// @return the track mask character at part-local `(x, z)`, or `' '` if
	/// the part has no tracks or the coordinates are outside the part
	public char trackAt( int x, int z )
	{
		if( tracks.isEmpty( ) || x < 0 || x >= StationLayout.CHUNK_SIZE || z < 0 || z >= StationLayout.CHUNK_SIZE ) return StationPalette.EMPTY;
		return tracks.get( z ).charAt( x );
	}
	
	public boolean hasTracks( )
	{
		return !tracks.isEmpty( );
	}
	
	/// Checks the geometry of this chunk part without resolving the palette or
	/// track rules.
	public DataResult< StationPart > validate( )
	{
		if( layers.isEmpty( ) ) return DataResult.error( ( ) -> "Station part must contain at least one layer" );
		
		for( int y = 0; y < layers.size( ); y++ )
		{
			List< String > layer = layers.get( y );
			if( layer.size( ) != StationLayout.CHUNK_SIZE )
			{
				String message = "Station part layer %d has %d rows; expected %d".formatted( y, layer.size( ), StationLayout.CHUNK_SIZE );
				return DataResult.error( ( ) -> message );
			}
			for( int z = 0; z < layer.size( ); z++ )
			{
				if( layer.get( z ).length( ) != StationLayout.CHUNK_SIZE )
				{
					String message = "Station part row %d in layer %d has %d characters; expected %d".formatted(
						z,
						y,
						layer.get( z ).length( ),
						StationLayout.CHUNK_SIZE
					);
					return DataResult.error( ( ) -> message );
				}
			}
		}
		
		if( !tracks.isEmpty( ) )
		{
			if( tracks.size( ) != StationLayout.CHUNK_SIZE )
				return DataResult.error( ( ) -> "Station part track mask has %d rows; expected %d".formatted( tracks.size( ), StationLayout.CHUNK_SIZE ) );
			for( int z = 0; z < tracks.size( ); z++ )
			{
				if( tracks.get( z ).length( ) != StationLayout.CHUNK_SIZE )
				{
					String message = "Station part track row %d has %d characters; expected %d".formatted(
						z,
						tracks.get( z ).length( ),
						StationLayout.CHUNK_SIZE
					);
					return DataResult.error( ( ) -> message );
				}
			}
		}
		
		return DataResult.success( this );
	}
}
