package studio.mnohrato.railwaynetwork.station;

import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.commands.arguments.blocks.BlockStateParser;
import net.minecraft.core.registries.BuiltInRegistries;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.Comparator;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

/// Maps the characters used by a station layout to weighted block states.
///
/// The single space character is reserved by the format and means "leave the
/// existing block untouched". A palette entry may not use it. To explicitly clear
/// a cell, add a different character whose alternatives include
/// `minecraft:air`.
public record StationPalette( Map< Character, List< WeightedBlockState > > palette )
{
	public static final char EMPTY = ' ';
	
	private static final Codec< BlockState > BLOCK_STATE_CODEC = Codec.STRING.comapFlatMap( StationPalette::parseBlockState, BlockStateParser::serialize );
	
	private record Raw( Map< String, Map< BlockState, Integer > > palette )
	{
		private static final Codec< Raw > CODEC = RecordCodecBuilder.create( instance -> instance
			.group( Codec.unboundedMap( Codec.STRING, Codec.unboundedMap( BLOCK_STATE_CODEC, Codec.INT ) ).fieldOf( "palette" ).forGetter( Raw::palette ) )
			.apply( instance, Raw::new ) );
	}
	
	public static final Codec< StationPalette > CODEC = Raw.CODEC.flatXmap( StationPalette::fromRaw, palette -> DataResult.success( palette.toRaw( ) ) );
	
	public StationPalette
	{
		Map< Character, List< WeightedBlockState > > copy = new LinkedHashMap<>( );
		palette.forEach( ( character, alternatives ) -> copy.put( character, List.copyOf( alternatives ) ) );
		palette = Collections.unmodifiableMap( copy );
	}
	
	/// @return the alternatives registered for `character`, or empty for an
	/// unknown character or the reserved blank character
	public @NotNull Optional< List< WeightedBlockState > > alternatives( char character )
	{
		return Optional.ofNullable( palette.get( character ) );
	}
	
	/// Chooses a block state from the palette entry for `character`.
	///
	/// The caller supplies the random source. World generation must fork or seed
	/// it from the world seed and the target position, never from a shared mutable
	/// generation order.
	///
	/// @exception IllegalArgumentException if `character` has no palette entry
	public BlockState sample( char character, RandomSource random )
	{
		List< WeightedBlockState > alternatives = palette.get( character );
		if( alternatives == null ) throw new IllegalArgumentException( "No station palette entry for '%s'".formatted( character ) );
		
		long totalWeight = 0;
		for( WeightedBlockState alternative : alternatives )
			totalWeight = Math.addExact( totalWeight, alternative.weight( ) );
		
		long roll = ( random.nextLong( ) >>> 1 ) % totalWeight;
		for( WeightedBlockState alternative : alternatives )
		{
			roll -= alternative.weight( );
			if( roll < 0 ) return alternative.state( );
		}
		
		throw new IllegalStateException( "Weighted station palette selection fell through" );
	}
	
	private static DataResult< StationPalette > fromRaw( @NotNull Raw raw )
	{
		if( raw.palette( ).isEmpty( ) ) return DataResult.error( ( ) -> "A station palette must contain at least one entry" );
		
		Map< Character, List< WeightedBlockState > > palette = new LinkedHashMap<>( );
		for( Map.Entry< String, Map< BlockState, Integer > > entry : raw.palette( ).entrySet( ) )
		{
			DataResult< Character > character = parseCharacter( entry.getKey( ) );
			if( character.error( ).isPresent( ) )
				return DataResult.error( ( ) -> "Invalid station palette key '%s': %s".formatted( entry.getKey( ), character.error( ).get( ).message( ) ) );
			
			char key = character.getOrThrow( false, message -> { } );
			if( Character.isWhitespace( key ) ) return DataResult.error( ( ) -> "Whitespace cannot be used as a station palette key: '%s'".formatted( entry.getKey( ) ) );
			
			if( entry.getValue( ).isEmpty( ) ) return DataResult.error( ( ) -> "Station palette entry '%s' must contain at least one block".formatted( entry.getKey( ) ) );
			
			List< WeightedBlockState > alternatives = new ArrayList<>( entry.getValue( ).size( ) );
			for( Map.Entry< BlockState, Integer > weighted : entry.getValue( ).entrySet( ) )
			{
				int weight = weighted.getValue( );
				if( weight <= 0 ) return DataResult.error( ( ) -> "Station palette entry '%s' has a non-positive weight for %s".formatted( entry.getKey( ), weighted.getKey( ) ) );
				alternatives.add( new WeightedBlockState( weighted.getKey( ), weight ) );
			}
			
			// Keep selection independent of JSON object iteration order.
			alternatives.sort( Comparator.comparing( alternative -> alternative.state( ).toString( ) ) );
			palette.put( key, List.copyOf( alternatives ) );
		}
		
		return DataResult.success( new StationPalette( palette ) );
	}
	
	@NotNull
	private Raw toRaw( )
	{
		Map< String, Map< BlockState, Integer > > palette = new LinkedHashMap<>( );
		for( Map.Entry< Character, List< WeightedBlockState > > entry : this.palette.entrySet( ) )
		{
			Map< BlockState, Integer > alternatives = new LinkedHashMap<>( );
			for( WeightedBlockState alternative : entry.getValue( ) )
				alternatives.put( alternative.state( ), alternative.weight( ) );
			palette.put( String.valueOf( entry.getKey( ) ), alternatives );
		}
		return new Raw( palette );
	}
	
	static DataResult< Character > parseCharacter( @NotNull String value )
	{
		if( value.codePointCount( 0, value.length( ) ) != 1 ) return DataResult.error( ( ) -> "Expected exactly one character" );
		
		char character = value.charAt( 0 );
		if( Character.isSurrogate( character ) ) return DataResult.error( ( ) -> "Supplementary characters are not supported" );
		return DataResult.success( character );
	}
	
	private static DataResult< BlockState > parseBlockState( String value )
	{
		try
		{
			return DataResult.success( BlockStateParser.parseForBlock( BuiltInRegistries.BLOCK.asLookup( ), value, false ).blockState( ) );
		}
		catch( CommandSyntaxException exception )
		{
			return DataResult.error( ( ) -> "Invalid block state '%s': %s".formatted( value, exception.getMessage( ) ) );
		}
	}
}
