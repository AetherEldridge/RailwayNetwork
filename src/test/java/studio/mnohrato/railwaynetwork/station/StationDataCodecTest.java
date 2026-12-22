package studio.mnohrato.railwaynetwork.station;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StationDataCodecTest
{
	private static final ResourceLocation LAYOUT_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station" );
	private static final ResourceLocation PALETTE_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/palette" );
	private static final ResourceLocation RULES_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/tracks" );
	
	@BeforeAll
	static void bootstrapRegistries( )
	{
		SharedConstants.tryDetectVersion( );
		try
		{
			Bootstrap.bootStrap( );
		}
		catch( Throwable ignored )
		{
			// Forge's NetworkHooks initialisation needs the full mod launcher. It
			// runs after BuiltInRegistries.bootStrap(), which is all these tests use.
		}
	}
	
	@Test
	void paletteCodecAcceptsWeightedAlternatives( )
	{
		JsonObject json = new JsonObject( );
		JsonObject palette = new JsonObject( );
		JsonObject stone = new JsonObject( );
		stone.addProperty( "minecraft:stone", 3 );
		stone.addProperty( "minecraft:andesite", 1 );
		palette.add( "A", stone );
		JsonObject air = new JsonObject( );
		air.addProperty( "minecraft:air", 1 );
		palette.add( ".", air );
		json.add( "palette", palette );
		
		StationPalette decoded = decode( StationPalette.CODEC, json );
		assertEquals( 2, decoded.palette( ).size( ) );
		assertEquals( 2, decoded.alternatives( 'A' ).orElseThrow( ).size( ) );
		assertTrue( decoded.alternatives( 'A' ).orElseThrow( ).stream( )
			.anyMatch( alternative -> alternative.state( ).equals( Blocks.STONE.defaultBlockState( ) )
			                          && alternative.weight( ) == 3 ) );
		assertEquals( Blocks.AIR.defaultBlockState( ), decoded.sample( '.', RandomSource.create( 1L ) ) );
	}
	
	@Test
	void paletteCodecRejectsReservedWhitespaceKey( )
	{
		JsonObject json = new JsonObject( );
		JsonObject palette = new JsonObject( );
		JsonObject stone = new JsonObject( );
		stone.addProperty( "minecraft:stone", 1 );
		palette.add( " ", stone );
		json.add( "palette", palette );
		
		DataResult< StationPalette > result = StationPalette.CODEC.parse( JsonOps.INSTANCE, json );
		assertTrue( result.error( ).isPresent( ) );
	}
	
	@Test
	void layoutCodecRequiresChunkAlignedFootprint( )
	{
		DataResult< StationLayout > valid = StationLayout.CODEC.parse( JsonOps.INSTANCE, layoutJson( 16, 16 ) );
		assertFalse( valid.error( ).isPresent( ) );
		assertEquals(
			16, valid.getOrThrow(
				false, message -> {
				}
			).width( )
		);
		
		DataResult< StationLayout > invalid = StationLayout.CODEC.parse( JsonOps.INSTANCE, layoutJson( 15, 16 ) );
		assertTrue( invalid.error( ).isPresent( ) );
	}
	
	@Test
	void trackRulesCodecRejectsUnknownGaugeCharacter( )
	{
		JsonObject json = new JsonObject( );
		json.addProperty( "rail_y", 0 );
		JsonArray rows = new JsonArray( );
		for( int z = 0; z < 16; z++ )
			rows.add( z == 0 ? "S               " : "                " );
		json.add( "rows", rows );
		JsonObject gauges = new JsonObject( );
		JsonArray standard = new JsonArray( );
		standard.add( "standard" );
		gauges.add( "S", standard );
		json.add( "gauges", gauges );
		
		StationTrackRules decoded = decode( StationTrackRules.CODEC, json );
		assertTrue( decoded.hasTrackAt( 0, 0 ) );
		assertEquals( List.of( TrackGauge.STANDARD ), decoded.gaugesAt( 0, 0 ).orElseThrow( ) );
		assertFalse( decoded.hasTrackAt( 1, 0 ) );
		
		rows.set( 0, new JsonPrimitive( "G               " ) );
		DataResult< StationTrackRules > invalid = StationTrackRules.CODEC.parse( JsonOps.INSTANCE, json );
		assertTrue( invalid.error( ).isPresent( ) );
	}
	
	@Test
	void templateValidationChecksCrossResourceConstraints( )
	{
		StationPalette palette = decode( StationPalette.CODEC, paletteJson( ) );
		StationLayout layout = decode( StationLayout.CODEC, layoutJson( 16, 16 ) );
		StationTrackRules rules = decode( StationTrackRules.CODEC, trackRulesJson( ) );
		StationTemplate template = new StationTemplate( LAYOUT_ID, layout, palette, rules );
		assertFalse( template.validate( ).error( ).isPresent( ) );
		
		StationLayout wrongSize = decode( StationLayout.CODEC, layoutJson( 32, 16 ) );
		DataResult< StationTemplate > mismatch = new StationTemplate( LAYOUT_ID, wrongSize, palette, rules ).validate( );
		assertTrue( mismatch.error( ).isPresent( ) );
	}
	
	@Test
	void codecsRoundTrip( )
	{
		RoundTrip.check( StationPalette.CODEC, decode( StationPalette.CODEC, paletteJson( ) ) );
		RoundTrip.check( StationLayout.CODEC, decode( StationLayout.CODEC, layoutJson( 16, 16 ) ) );
		RoundTrip.check( StationTrackRules.CODEC, decode( StationTrackRules.CODEC, trackRulesJson( ) ) );
	}
	
	@Test
	void resolverJoinsReferencedResources( )
	{
		StationPalette palette = decode( StationPalette.CODEC, paletteJson( ) );
		StationLayout layout = decode( StationLayout.CODEC, layoutJson( 16, 16 ) );
		StationTrackRules rules = decode( StationTrackRules.CODEC, trackRulesJson( ) );
		
		DataResult< Map< ResourceLocation, StationTemplate > > resolved = StationTemplateResolver.resolve(
			Map.of( LAYOUT_ID, layout ),
			Map.of( PALETTE_ID, palette ),
			Map.of( RULES_ID, rules )
		);
		assertFalse( resolved.error( ).isPresent( ) );
		assertTrue( resolved.getOrThrow(
			false, message -> {
			}
		).containsKey( LAYOUT_ID ) );
		
		DataResult< Map< ResourceLocation, StationTemplate > > missingPalette = StationTemplateResolver.resolve(
			Map.of( LAYOUT_ID, layout ),
			Map.of( ),
			Map.of( RULES_ID, rules )
		);
		assertTrue( missingPalette.error( ).isPresent( ) );
	}
	
	@NonNull
	private static JsonObject paletteJson( )
	{
		JsonObject json = new JsonObject( );
		JsonObject palette = new JsonObject( );
		JsonObject stone = new JsonObject( );
		stone.addProperty( "minecraft:stone", 3 );
		stone.addProperty( "minecraft:andesite", 1 );
		palette.add( "A", stone );
		JsonObject air = new JsonObject( );
		air.addProperty( "minecraft:air", 1 );
		palette.add( ".", air );
		json.add( "palette", palette );
		return json;
	}
	
	@NonNull
	private static JsonObject layoutJson( int width, int depth )
	{
		JsonObject json = new JsonObject( );
		json.addProperty( "palette", PALETTE_ID.toString( ) );
		json.addProperty( "track_rules", RULES_ID.toString( ) );
		
		JsonArray layers = new JsonArray( );
		JsonArray layer = new JsonArray( );
		String row = ".".repeat( width );
		for( int z = 0; z < depth; z++ )
			layer.add( row );
		layers.add( layer );
		json.add( "layers", layers );
		return json;
	}
	
	@NonNull
	private static JsonObject trackRulesJson( )
	{
		JsonObject json = new JsonObject( );
		json.addProperty( "rail_y", 0 );
		JsonArray rows = new JsonArray( );
		for( int z = 0; z < 16; z++ )
			rows.add( z == 0 ? "S               " : "                " );
		json.add( "rows", rows );
		
		JsonObject gauges = new JsonObject( );
		JsonArray standard = new JsonArray( );
		standard.add( "standard" );
		gauges.add( "S", standard );
		json.add( "gauges", gauges );
		return json;
	}
	
	@NonNull
	private static < T > T decode( @NonNull Codec< T > codec, JsonElement json )
	{
		DataResult< T > result = codec.parse( JsonOps.INSTANCE, json );
		if( result.error( ).isPresent( ) )
			throw new AssertionError( result.error( ).get( ).message( ) );
		return result.getOrThrow(
			false, message -> {
			}
		);
	}
	
	private static final class RoundTrip
	{
		private static < T > void check( @NonNull Codec< T > codec, T original )
		{
			JsonElement encoded = codec.encodeStart( JsonOps.INSTANCE, original ).getOrThrow(
				false, message -> {
				}
			);
			T decoded = decode( codec, encoded );
			assertEquals( original, decoded );
		}
	}
}
