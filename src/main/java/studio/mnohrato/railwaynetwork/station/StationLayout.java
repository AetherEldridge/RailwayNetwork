package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;

/// The block layout of a station body.
///
/// Coordinates are local to the station bounding box: `x` runs from west
/// to east, `z` from north to south and `y` upwards. The first list
/// entry is the lowest layer. Each layer contains `depth` rows, and every
/// row contains `width` characters.
///
/// Track blocks are deliberately not part of this matrix. The two required
/// resource locations point at a [StationPalette] and a
/// [StationTrackRules] respectively. They are resolved by
/// [StationTemplateResolver], not by this record, so that the same palette
/// or rule set can be reused by several layouts.
///
/// Width and depth must be multiples of 16: the station footprint is
/// chunk-aligned so that a chunk can place only its own part of a large station.
/// The height is not constrained.
public record StationLayout( ResourceLocation palette, ResourceLocation trackRules, List< List< String > > layers )
{
	public static final int CHUNK_SIZE = 16;
	
	private record Raw( ResourceLocation palette, ResourceLocation trackRules, List< List< String > > layers )
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance.group(
			ResourceLocation.CODEC.fieldOf( "palette" ).forGetter( Raw::palette ),
			ResourceLocation.CODEC.fieldOf( "track_rules" ).forGetter( Raw::trackRules ),
			Codec.list( Codec.list( Codec.STRING ) ).fieldOf( "layers" ).forGetter( Raw::layers )
		).apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationLayout > CODEC = Raw.CODEC.flatXmap( StationLayout::fromRaw, layout -> DataResult.success( layout.toRaw( ) ) );
	
	public StationLayout
	{
		List< List< String > > copiedLayers = new ArrayList<>( layers.size( ) );
		for( List< String > layer : layers ) copiedLayers.add( List.copyOf( layer ) );
		layers = List.copyOf( copiedLayers );
	}
	
	/// Codes the layout while keeping validation in the codec error channel.
	private static DataResult< StationLayout > fromRaw( @NotNull Raw raw )
	{
		return new StationLayout( raw.palette( ), raw.trackRules( ), raw.layers( ) ).validate( );
	}
	
	@NotNull
	private Raw toRaw( )
	{
		return new Raw( palette, trackRules, layers );
	}
	
	public int height( )
	{
		return layers.size( );
	}
	
	public int depth( )
	{
		if( layers.isEmpty( ) || layers.get( 0 ).isEmpty( ) ) return 0;
		return layers.get( 0 ).size( );
	}
	
	public int width( )
	{
		if( depth( ) == 0 || layers.get( 0 ).get( 0 ).isEmpty( ) ) return 0;
		return layers.get( 0 ).get( 0 ).length( );
	}
	
	/// @return the character at local coordinates, or `' '` if the
	/// coordinates are outside the matrix
	public char at( int x, int y, int z )
	{
		if( x < 0 || x >= width( ) || y < 0 || y >= height( ) || z < 0 || z >= depth( ) ) return StationPalette.EMPTY;
		return layers.get( y ).get( z ).charAt( x );
	}
	
	/// Checks the geometry of the matrix without resolving the referenced
	/// palette or track rules.
	public DataResult< StationLayout > validate( )
	{
		if( layers.isEmpty( ) ) return DataResult.error( ( ) -> "Station layout must contain at least one layer" );
		
		if( layers.get( 0 ).isEmpty( ) ) return DataResult.error( ( ) -> "Station layout layers must contain at least one row" );
		
		int width = width( );
		int depth = depth( );
		if( width <= 0 ) return DataResult.error( ( ) -> "Station layout rows must not be empty" );
		
		for( int y = 0; y < layers.size( ); y++ )
		{
			List< String > layer = layers.get( y );
			if( layer.size( ) != depth )
			{
				String message = "Station layout layer %d has %d rows; expected %d".formatted( y, layer.size( ), depth );
				return DataResult.error( ( ) -> message );
			}
			for( int z = 0; z < layer.size( ); z++ )
			{
				if( layer.get( z ).length( ) != width )
				{
					String message = "Station layout row %d in layer %d has %d characters; expected %d".formatted( z, y, layer.get( z ).length( ), width );
					return DataResult.error( ( ) -> message );
				}
			}
		}
		
		if( width % CHUNK_SIZE != 0 ) return DataResult.error( ( ) -> "Station layout width (%d) must be a multiple of %d blocks".formatted( width, CHUNK_SIZE ) );
		if( depth % CHUNK_SIZE != 0 ) return DataResult.error( ( ) -> "Station layout depth (%d) must be a multiple of %d blocks".formatted( depth, CHUNK_SIZE ) );
		
		return DataResult.success( this );
	}
}
