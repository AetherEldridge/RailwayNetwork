package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.List;
import java.util.Optional;

/// Describes how a station is assembled from chunk-sized [StationPart]s.
///
/// A station is a `dimx` by `dimz` grid of parts. Every part occupies exactly
/// one 16x16 chunk column and contains the blocks for the full station height,
/// so a world generator can place a large station one chunk at a time without
/// touching its neighbours.
///
/// `parts` is indexed `[chunkX][chunkZ]`: the outer list runs west to east and
/// the inner list runs north to south, following the convention of the
/// LostCities multi-building format. A block at station-local `(x, y, z)`
/// therefore lives in part `parts[x / 16][z / 16]` at part-local
/// `(x % 16, y, z % 16)`.
///
/// The palette and track rules are referenced by resource location and are
/// resolved by [StationTemplateResolver], not by this record, so the same
/// palette or rule set can be reused by several layouts.
public record StationLayout(
	ResourceLocation palette,
	ResourceLocation trackRules,
	int dimX,
	int dimZ,
	int height,
	List< List< ResourceLocation > > parts
)
{
	public static final int CHUNK_SIZE = 16;
	
	private record Raw(
		ResourceLocation palette,
		ResourceLocation trackRules,
		int dimX,
		int dimZ,
		int height,
		List< List< ResourceLocation > > parts
	)
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance.group(
			ResourceLocation.CODEC.fieldOf( "palette" ).forGetter( Raw::palette ),
			ResourceLocation.CODEC.fieldOf( "track_rules" ).forGetter( Raw::trackRules ),
			Codec.INT.fieldOf( "dimx" ).forGetter( Raw::dimX ),
			Codec.INT.fieldOf( "dimz" ).forGetter( Raw::dimZ ),
			Codec.INT.fieldOf( "height" ).forGetter( Raw::height ),
			Codec.list( Codec.list( ResourceLocation.CODEC ) ).fieldOf( "parts" ).forGetter( Raw::parts )
		).apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationLayout > CODEC = Raw.CODEC.flatXmap( StationLayout::fromRaw, layout -> DataResult.success( layout.toRaw( ) ) );
	
	public StationLayout
	{
		List< List< ResourceLocation > > copiedParts = new ArrayList<>( parts.size( ) );
		for( List< ResourceLocation > column : parts ) copiedParts.add( List.copyOf( column ) );
		parts = List.copyOf( copiedParts );
	}
	
	/// Codes the layout while keeping validation in the codec error channel.
	private static DataResult< StationLayout > fromRaw( @NotNull Raw raw )
	{
		return new StationLayout( raw.palette( ), raw.trackRules( ), raw.dimX( ), raw.dimZ( ), raw.height( ), raw.parts( ) ).validate( );
	}
	
	@NotNull
	private Raw toRaw( )
	{
		return new Raw( palette, trackRules, dimX, dimZ, height, parts );
	}
	
	/// @return the station width in blocks, including all chunk padding
	public int width( )
	{
		return dimX * CHUNK_SIZE;
	}
	
	/// @return the station depth in blocks, including all chunk padding
	public int depth( )
	{
		return dimZ * CHUNK_SIZE;
	}
	
	/// @return the number of chunk columns along the X axis
	public int chunkCountX( )
	{
		return dimX;
	}
	
	/// @return the number of chunk columns along the Z axis
	public int chunkCountZ( )
	{
		return dimZ;
	}
	
	/// @return the part resource that occupies local chunk `(chunkX, chunkZ)`
	public Optional< ResourceLocation > partAt( int chunkX, int chunkZ )
	{
		if( chunkX < 0 || chunkX >= dimX || chunkZ < 0 || chunkZ >= dimZ ) return Optional.empty( );
		return Optional.ofNullable( parts.get( chunkX ).get( chunkZ ) );
	}
	
	/// Checks the geometry of the part grid without resolving the referenced
	/// parts, palette or track rules.
	public DataResult< StationLayout > validate( )
	{
		if( dimX <= 0 || dimZ <= 0 )
			return DataResult.error( ( ) -> "Station layout dimensions must be positive, got %dx%d chunks".formatted( dimX, dimZ ) );
		
		if( height <= 0 ) return DataResult.error( ( ) -> "Station layout height must be positive, got " + height );
		
		if( parts.size( ) != dimX )
			return DataResult.error( ( ) -> "Station layout has %d chunk columns in X; expected %d".formatted( parts.size( ), dimX ) );
		
		for( int chunkX = 0; chunkX < dimX; chunkX++ )
		{
			List< ResourceLocation > column = parts.get( chunkX );
			if( column.size( ) != dimZ )
			{
				String message = "Station layout column %d has %d chunks in Z; expected %d".formatted( chunkX, column.size( ), dimZ );
				return DataResult.error( ( ) -> message );
			}
			for( int chunkZ = 0; chunkZ < dimZ; chunkZ++ )
			{
				if( column.get( chunkZ ) == null )
				{
					String message = "Station layout part at chunk (%d, %d) is missing".formatted( chunkX, chunkZ );
					return DataResult.error( ( ) -> message );
				}
			}
		}
		
		return DataResult.success( this );
	}
}
