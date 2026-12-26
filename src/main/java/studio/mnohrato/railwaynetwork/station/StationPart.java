package studio.mnohrato.railwaynetwork.station;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.DynamicOps;
import com.mojang.serialization.MapCodec;
import com.mojang.serialization.MapLike;
import com.mojang.serialization.RecordBuilder;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.TagParser;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.stream.Stream;

/// One chunk-sized tile of a station.
///
/// A part is a 16x16 column that covers the full station height. Its
/// `layers` use the same local coordinates as the old whole-station matrix:
/// `x` runs west to east, `z` runs north to south and `y` upwards. The first
/// list entry is the lowest layer, each layer contains 16 rows and every row
/// contains 16 characters. The meaning of a character is defined by the
/// station palette.
///
/// Track blocks are ordinary layer characters. They are stored and placed with
/// the rest of the station, so the station data alone is enough to reproduce
/// its internal track layout. [StationTrackRules] only describes the track
/// cells on the outside of the station that another railway may connect to.
///
/// `nbts` maps part-local `(x, y, z)` positions to block-entity NBT. The
/// coordinates use the same origin as `layers`, so `x` and `z` are in
/// `[0, 16)` and `y` is in `[0, height)`. In JSON the map keys are
/// written as `"x,y,z"` and the values are SNBT strings. SNBT is used instead
/// of the structured `CompoundTag` codec because JSON cannot preserve every
/// NBT numeric and array tag type.
///
/// Incomplete edge chunks produced by the NBT converter fill their unused
/// cells with a palette entry for `minecraft:structure_void` or
/// `minecraft:barrier`. They are ordinary palette characters here; the
/// placement layer can recognise those block states and treat them as
/// reserved cells.
public record StationPart( List< List< String > > layers, Map< BlockPos, CompoundTag > nbts )
{
	private static final Codec< BlockPos > POSITION_CODEC = Codec.STRING.comapFlatMap( StationPart::parsePosition, StationPart::formatPosition );
	
	private static final Codec< CompoundTag > SNBT_CODEC = Codec.STRING.comapFlatMap( StationPart::parseSnbt, CompoundTag::toString );
	
	private static final Codec< Map< BlockPos, CompoundTag > > NBT_MAP_CODEC = Codec.unboundedMap( POSITION_CODEC, SNBT_CODEC );
	
	private record Raw( List< List< String > > layers, Map< BlockPos, CompoundTag > nbts )
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance.group(
			Codec.list( Codec.list( Codec.STRING ) ).fieldOf( "layers" ).forGetter( Raw::layers ),
			strictOptionalField( "nbts", NBT_MAP_CODEC, Map.of( ) ).forGetter( Raw::nbts )
		).apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationPart > CODEC = Raw.CODEC.flatXmap( StationPart::fromRaw, part -> DataResult.success( part.toRaw( ) ) );
	
	public StationPart
	{
		List< List< String > > copiedLayers = new ArrayList<>( layers.size( ) );
		for( List< String > layer : layers ) copiedLayers.add( List.copyOf( layer ) );
		layers = List.copyOf( copiedLayers );
		nbts = Collections.unmodifiableMap( new LinkedHashMap<>( nbts ) );
	}
	
	private static DataResult< StationPart > fromRaw( @NotNull Raw raw )
	{
		return new StationPart( raw.layers( ), raw.nbts( ) ).validate( );
	}
	
	@NotNull
	private Raw toRaw( )
	{
		return new Raw( layers, nbts );
	}
	
	@NotNull
	private static DataResult< BlockPos > parsePosition( @NotNull String value )
	{
		String[] parts = value.split( ",", -1 );
		if( parts.length != 3 ) return DataResult.error( ( ) -> "Invalid NBT position '%s'; expected 'x,y,z'".formatted( value ) );
		
		try
		{
			return DataResult.success( new BlockPos(
				Integer.parseInt( parts[0].trim( ) ),
				Integer.parseInt( parts[1].trim( ) ),
				Integer.parseInt( parts[2].trim( ) )
			) );
		}
		catch( NumberFormatException exception )
		{
			return DataResult.error( ( ) -> "Invalid NBT position '%s'; expected integer 'x,y,z'".formatted( value ) );
		}
	}
	
	@NotNull
	private static String formatPosition( @NotNull BlockPos pos )
	{
		return "%d,%d,%d".formatted( pos.getX( ), pos.getY( ), pos.getZ( ) );
	}
	
	@NotNull
	private static DataResult< CompoundTag > parseSnbt( @NotNull String value )
	{
		try
		{
			return DataResult.success( TagParser.parseTag( value ) );
		}
		catch( CommandSyntaxException exception )
		{
			return DataResult.error( ( ) -> "Invalid block-entity NBT: " + exception.getMessage( ) );
		}
	}
	
	/// Like [Codec#optionalFieldOf(String, Object)], but an invalid value is an
	/// error instead of silently falling back to the default.
	private static < A > MapCodec< A > strictOptionalField( @NotNull String name, @NotNull Codec< A > codec, @NotNull A defaultValue )
	{
		return new MapCodec<>( )
		{
			@Override
			public < T > DataResult< A > decode( @NotNull DynamicOps< T > ops, @NotNull MapLike< T > input )
			{
				T value = input.get( name );
				return value == null ? DataResult.success( defaultValue ) : codec.parse( ops, value );
			}
			
			@Override
			public < T > RecordBuilder< T > encode( @NotNull A input, @NotNull DynamicOps< T > ops, @NotNull RecordBuilder< T > prefix )
			{
				if( Objects.equals( input, defaultValue ) ) return prefix;
				return prefix.add( name, codec.encodeStart( ops, input ) );
			}
			
			@Override
			public < T > Stream< T > keys( @NotNull DynamicOps< T > ops )
			{
				return Stream.of( ops.createString( name ) );
			}
		};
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
	
	/// Checks the geometry of this chunk part without resolving the palette.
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
		
		for( Map.Entry< BlockPos, CompoundTag > entry : nbts.entrySet( ) )
		{
			BlockPos pos = entry.getKey( );
			if( pos.getX( ) < 0 || pos.getX( ) >= StationLayout.CHUNK_SIZE
			    || pos.getY( ) < 0 || pos.getY( ) >= layers.size( )
			    || pos.getZ( ) < 0 || pos.getZ( ) >= StationLayout.CHUNK_SIZE )
			{
				String message = "Station part NBT position (%d, %d, %d) is outside the part (x,z in [0, 16), y in [0, %d))".formatted(
					pos.getX( ),
					pos.getY( ),
					pos.getZ( ),
					layers.size( )
				);
				return DataResult.error( ( ) -> message );
			}
		}
		
		return DataResult.success( this );
	}
}
