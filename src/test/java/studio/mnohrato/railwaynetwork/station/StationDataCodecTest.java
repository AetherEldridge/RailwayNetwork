package studio.mnohrato.railwaynetwork.station;

import com.google.gson.JsonArray;
import com.google.gson.JsonElement;
import com.google.gson.JsonObject;
import com.google.gson.JsonParser;
import com.google.gson.JsonPrimitive;
import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.JsonOps;
import net.minecraft.SharedConstants;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.Tag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.Bootstrap;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.block.Blocks;
import org.jspecify.annotations.NonNull;
import org.junit.jupiter.api.BeforeAll;
import org.junit.jupiter.api.Test;

import java.io.IOException;
import java.io.InputStream;
import java.io.InputStreamReader;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Map;

import static org.junit.jupiter.api.Assertions.*;

class StationDataCodecTest
{
	private static final ResourceLocation LAYOUT_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station" );
	private static final ResourceLocation PALETTE_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/palette" );
	private static final ResourceLocation RULES_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/track_rules" );
	private static final ResourceLocation PART_00_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/0_0" );
	private static final ResourceLocation PART_10_ID = ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/1_0" );
	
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
	void partCodecRequiresChunkSizedMatrices( )
	{
		StationPart valid = decode( StationPart.CODEC, partJson( 1, 'A', "S               " ) );
		assertEquals( 1, valid.height( ) );
		assertEquals( 'A', valid.at( 0, 0, 0 ) );
		assertEquals( 'S', valid.trackAt( 0, 0 ) );
		assertTrue( valid.hasTracks( ) );
		
		JsonObject badRow = partJson( 1, 'A', "S               " );
		badRow.getAsJsonArray( "layers" ).get( 0 ).getAsJsonArray( ).set( 0, new JsonPrimitive( ".".repeat( 15 ) ) );
		assertTrue( StationPart.CODEC.parse( JsonOps.INSTANCE, badRow ).error( ).isPresent( ) );
		
		JsonObject badTrackRow = partJson( 1, 'A', "S".repeat( 15 ) );
		assertTrue( StationPart.CODEC.parse( JsonOps.INSTANCE, badTrackRow ).error( ).isPresent( ) );
		
		JsonObject noTracks = partJson( 1, 'A' );
		StationPart withoutTracks = decode( StationPart.CODEC, noTracks );
		assertFalse( withoutTracks.hasTracks( ) );
		assertEquals( StationPalette.EMPTY, withoutTracks.trackAt( 0, 0 ) );
	}
	
	@Test
	void layoutCodecRequiresPartGridMatchingDimensions( )
	{
		StationLayout valid = decode( StationLayout.CODEC, layoutJson( 2, 1, 1, List.of(
			List.of( PART_00_ID ),
			List.of( PART_10_ID )
		) ) );
		assertEquals( 32, valid.width( ) );
		assertEquals( 16, valid.depth( ) );
		assertEquals( 2, valid.chunkCountX( ) );
		assertEquals( 1, valid.chunkCountZ( ) );
		assertEquals( PART_00_ID, valid.partAt( 0, 0 ).orElseThrow( ) );
		assertEquals( PART_10_ID, valid.partAt( 1, 0 ).orElseThrow( ) );
		assertTrue( valid.partAt( 2, 0 ).isEmpty( ) );
		
		DataResult< StationLayout > wrongColumns = StationLayout.CODEC.parse(
			JsonOps.INSTANCE,
			layoutJson( 2, 1, 1, List.of( List.of( PART_00_ID ) ) )
		);
		assertTrue( wrongColumns.error( ).isPresent( ) );
		
		DataResult< StationLayout > wrongRows = StationLayout.CODEC.parse(
			JsonOps.INSTANCE,
			layoutJson( 1, 2, 1, List.of( List.of( PART_00_ID ) ) )
		);
		assertTrue( wrongRows.error( ).isPresent( ) );
	}
	
	@Test
	void partCodecReadsPartLocalBlockEntityNbt( )
	{
		JsonObject json = partJson( 2, 'A', "S               " );
		JsonObject nbts = new JsonObject( );
		nbts.addProperty( "3,1,4", "{id:\"minecraft:chest\",Items:[]}" );
		json.add( "nbts", nbts );
		
		StationPart part = decode( StationPart.CODEC, json );
		CompoundTag nbt = part.nbts( ).get( new BlockPos( 3, 1, 4 ) );
		assertNotNull( nbt );
		assertEquals( "minecraft:chest", nbt.getString( "id" ) );
		assertTrue( nbt.getList( "Items", Tag.TAG_COMPOUND ).isEmpty( ) );
		RoundTrip.check( StationPart.CODEC, part );
	}
	
	@Test
	void partCodecRejectsMalformedOrOutOfBoundsNbt( )
	{
		JsonObject badKey = partJson( 1, 'A' );
		JsonObject badKeyNbts = new JsonObject( );
		badKeyNbts.addProperty( "3;1;4", "{id:\"minecraft:chest\"}" );
		badKey.add( "nbts", badKeyNbts );
		assertTrue( StationPart.CODEC.parse( JsonOps.INSTANCE, badKey ).error( ).isPresent( ) );
		
		JsonObject outOfBounds = partJson( 1, 'A' );
		JsonObject outOfBoundsNbts = new JsonObject( );
		outOfBoundsNbts.addProperty( "16,0,0", "{id:\"minecraft:chest\"}" );
		outOfBounds.add( "nbts", outOfBoundsNbts );
		assertTrue( StationPart.CODEC.parse( JsonOps.INSTANCE, outOfBounds ).error( ).isPresent( ) );
		
		JsonObject badSnbt = partJson( 1, 'A' );
		JsonObject badSnbtNbts = new JsonObject( );
		badSnbtNbts.addProperty( "0,0,0", "{id:" );
		badSnbt.add( "nbts", badSnbtNbts );
		assertTrue( StationPart.CODEC.parse( JsonOps.INSTANCE, badSnbt ).error( ).isPresent( ) );
	}
	
	@Test
	void trackRulesCodecReadsGaugePalette( )
	{
		StationTrackRules rules = decode( StationTrackRules.CODEC, trackRulesJson( ) );
		assertEquals( 0, rules.railY( ) );
		assertTrue( rules.hasGauge( 'S' ) );
		assertEquals( List.of( TrackGauge.STANDARD ), rules.gaugePalette( ).get( 'S' ) );
		
		JsonObject duplicate = trackRulesJson( );
		duplicate.getAsJsonObject( "gauges" ).getAsJsonArray( "S" ).add( new JsonPrimitive( "standard" ) );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, duplicate ).error( ).isPresent( ) );
	}
	
	@Test
	void templateValidationChecksCrossResourceConstraints( )
	{
		StationTemplate template = template( 1, 1, 1, new char[] { 'A', '.' }, List.of( "S               " ) );
		assertFalse( template.validate( ).error( ).isPresent( ) );
		
		StationTemplate wrongHeight = template( 1, 2, 1, new char[] { 'A', '.' }, List.of( "S               " ) );
		assertTrue( wrongHeight.validate( ).error( ).isPresent( ) );
		
		StationTemplate unknownBlock = template( 1, 1, 1, new char[] { 'B', '.' }, List.of( "S               " ) );
		assertTrue( unknownBlock.validate( ).error( ).isPresent( ) );
		
		StationTemplate unknownGauge = template( 1, 1, 1, new char[] { 'A', '.' }, List.of( "G               " ) );
		assertTrue( unknownGauge.validate( ).error( ).isPresent( ) );
		
		StationTemplate noTracks = template( 1, 1, 1, new char[] { 'A', '.' }, null );
		assertTrue( noTracks.validate( ).error( ).isPresent( ) );
	}
	
	@Test
	void codecsRoundTrip( )
	{
		RoundTrip.check( StationPalette.CODEC, decode( StationPalette.CODEC, paletteJson( ) ) );
		RoundTrip.check( StationPart.CODEC, decode( StationPart.CODEC, partJson( 1, 'A', "S               " ) ) );
		RoundTrip.check( StationPart.CODEC, decode( StationPart.CODEC, partJson( 1, 'A' ) ) );
		RoundTrip.check( StationTrackRules.CODEC, decode( StationTrackRules.CODEC, trackRulesJson( ) ) );
		RoundTrip.check( StationLayout.CODEC, decode( StationLayout.CODEC, layoutJson( 2, 1, 1, List.of(
			List.of( PART_00_ID ),
			List.of( PART_10_ID )
		) ) ) );
	}
	
	@Test
	void resolverJoinsReferencedResources( )
	{
		StationPalette palette = decode( StationPalette.CODEC, paletteJson( ) );
		StationLayout layout = decode( StationLayout.CODEC, layoutJson( 1, 1, 1, List.of( List.of( PART_00_ID ) ) ) );
		StationTrackRules rules = decode( StationTrackRules.CODEC, trackRulesJson( ) );
		StationPart part = decode( StationPart.CODEC, partJson( 1, 'A', "S               " ) );
		
		DataResult< Map< ResourceLocation, StationTemplate > > resolved = StationTemplateResolver.resolve(
			Map.of( LAYOUT_ID, layout ),
			Map.of( PART_00_ID, part ),
			Map.of( PALETTE_ID, palette ),
			Map.of( RULES_ID, rules )
		);
		assertFalse( resolved.error( ).isPresent( ) );
		StationTemplate template = resolved.getOrThrow(
			false, message -> {
			}
		).get( LAYOUT_ID );
		assertNotNull( template );
		assertSame( part, template.partAtChunk( 0, 0 ).orElseThrow( ) );
		
		DataResult< Map< ResourceLocation, StationTemplate > > missingPalette = StationTemplateResolver.resolve(
			Map.of( LAYOUT_ID, layout ),
			Map.of( PART_00_ID, part ),
			Map.of( ),
			Map.of( RULES_ID, rules )
		);
		assertTrue( missingPalette.error( ).isPresent( ) );
		
		DataResult< Map< ResourceLocation, StationTemplate > > missingPart = StationTemplateResolver.resolve(
			Map.of( LAYOUT_ID, layout ),
			Map.of( ),
			Map.of( PALETTE_ID, palette ),
			Map.of( RULES_ID, rules )
		);
		assertTrue( missingPart.error( ).isPresent( ) );
	}
	
	@Test
	void templateAddressesBlocksThroughChunkParts( )
	{
		StationTemplate template = template( 2, 1, 1, new char[] { 'A', '.' }, List.of( "S               " ) );
		assertEquals( 'A', template.at( 0, 0, 0 ) );
		assertEquals( 'A', template.at( 15, 0, 0 ) );
		assertEquals( '.', template.at( 16, 0, 0 ) );
		assertEquals( StationPalette.EMPTY, template.at( -1, 0, 0 ) );
		assertEquals( StationPalette.EMPTY, template.at( 0, 1, 0 ) );
		assertEquals( 'S', template.trackAt( 0, 0 ) );
		assertEquals( StationPalette.EMPTY, template.trackAt( 16, 0 ) );
		assertEquals( 2, template.parts( ).size( ) );
	}
	
	@Test
	void builtInStationLoadsAsChunkPuzzle( ) throws IOException
	{
		StationLayout layout = decode( StationLayout.CODEC, readResource( "/data/railwaynetwork/railwaynetwork/stations/station_1.json" ) );
		StationTrackRules rules = decode(
			StationTrackRules.CODEC,
			readResource( "/data/" + layout.trackRules( ).getNamespace( ) + "/railwaynetwork/track_rules/" + layout.trackRules( ).getPath( ) + ".json" )
		);
		
		Map< ResourceLocation, StationPart > parts = new HashMap<>( );
		for( List< ResourceLocation > column : layout.parts( ) )
		{
			for( ResourceLocation partId : column )
				parts.put(
					partId,
					decode(
						StationPart.CODEC,
						readResource( "/data/" + partId.getNamespace( ) + "/railwaynetwork/station_parts/" + partId.getPath( ) + ".json" )
					)
				);
		}
		assertEquals( 16, layout.chunkCountX( ) );
		assertEquals( 6, layout.chunkCountZ( ) );
		assertEquals( 256, layout.width( ) );
		assertEquals( 96, layout.depth( ) );
		assertEquals( 28, layout.height( ) );
		assertFalse( layout.validate( ).error( ).isPresent( ) );
		assertEquals( 96, parts.size( ) );
		
		int nbtCount = 0;
		for( StationPart part : parts.values( ) )
		{
			nbtCount += part.nbts( ).size( );
			assertFalse( part.validate( ).error( ).isPresent( ) );
			assertEquals( layout.height( ), part.height( ) );
			for( int z = 0; z < 16; z++ )
			{
				for( int x = 0; x < 16; x++ )
				{
					char track = part.trackAt( x, z );
					if( track != StationPalette.EMPTY ) assertTrue( rules.hasGauge( track ) );
				}
			}
		}
		assertEquals( 100, nbtCount );
		
		StationPart nbtPart = parts.get( ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "station_1/1_2" ) );
		assertNotNull( nbtPart );
		CompoundTag stationNbt = nbtPart.nbts( ).get( new BlockPos( 5, 1, 6 ) );
		assertNotNull( stationNbt );
		assertEquals( "create:track_station", stationNbt.getString( "id" ) );
		assertEquals( 3, stationNbt.getList( "PrevAxis", Tag.TAG_DOUBLE ).size( ) );
		
		// The NBT fixture is 87 blocks deep, so the last chunk row (local
		// z=7..15) is padding filled with the configured reserved block.
		StationPart corner = parts.get( ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "station_1/0_5" ) );
		assertNotNull( corner );
		assertEquals( 'S', corner.trackAt( 0, 2 ) );
		char reserved = corner.at( 0, 0, 7 );
		assertNotEquals( StationPalette.EMPTY, reserved );
		assertNotEquals( '.', reserved );
		for( int y = 0; y < layout.height( ); y++ )
		{
			for( int z = 7; z < 16; z++ )
			{
				for( int x = 0; x < 16; x++ ) assertEquals( reserved, corner.at( x, y, z ) );
			}
		}
	}
	
	/// Builds and resolves a station whose first part uses the first character
	/// and every further part uses the second character. The track mask, when
	/// non-null, is applied to the first part only.
	@NonNull
	private static StationTemplate template( int chunkCountX, int layoutHeight, int partHeight, char[] blockChars, List< String > trackRows )
	{
		StationPalette palette = decode( StationPalette.CODEC, paletteJson( ) );
		StationLayout layout = decode(
			StationLayout.CODEC,
			layoutJson( chunkCountX, 1, layoutHeight, chunkColumns( chunkCountX, 1 ) )
		);
		StationTrackRules rules = decode( StationTrackRules.CODEC, trackRulesJson( ) );
		
		List< List< StationPart > > parts = new java.util.ArrayList<>( );
		for( int chunkX = 0; chunkX < chunkCountX; chunkX++ )
		{
			StationPart part = decode(
				StationPart.CODEC,
				partJson( partHeight, blockChars[ Math.min( chunkX, blockChars.length - 1 ) ], chunkX == 0 ? trackRows : null )
			);
			parts.add( List.of( part ) );
		}
		return new StationTemplate( LAYOUT_ID, layout, palette, rules, parts );
	}
	
	@NonNull
	private static List< List< ResourceLocation > > chunkColumns( int chunkCountX, int chunkCountZ )
	{
		List< List< ResourceLocation > > columns = new java.util.ArrayList<>( );
		for( int chunkX = 0; chunkX < chunkCountX; chunkX++ )
		{
			List< ResourceLocation > column = new java.util.ArrayList<>( );
			for( int chunkZ = 0; chunkZ < chunkCountZ; chunkZ++ )
				column.add( ResourceLocation.fromNamespaceAndPath( "railwaynetwork", "test_station/" + chunkX + "_" + chunkZ ) );
			columns.add( column );
		}
		return columns;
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
	
	/// @param height number of layers in the generated part, starting from air
	/// @param fill the character used for the first layer
	/// @param trackRows optional track rows applied to the first layer
	@NonNull
	private static JsonObject partJson( int height, char fill, List< String > trackRows )
	{
		JsonObject json = new JsonObject( );
		JsonArray layers = new JsonArray( );
		for( int y = 0; y < height; y++ )
		{
			JsonArray layer = new JsonArray( );
			String row = String.valueOf( y == 0 ? fill : '.' ).repeat( 16 );
			for( int z = 0; z < 16; z++ ) layer.add( row );
			layers.add( layer );
		}
		json.add( "layers", layers );
		
		if( trackRows != null )
		{
			JsonArray tracks = new JsonArray( );
			for( int z = 0; z < 16; z++ ) tracks.add( z < trackRows.size( ) ? trackRows.get( z ) : " ".repeat( 16 ) );
			json.add( "tracks", tracks );
		}
		return json;
	}
	
	@NonNull
	private static JsonObject partJson( int height, char fill, String trackRow )
	{
		return partJson( height, fill, trackRow == null ? null : List.of( trackRow ) );
	}
	
	@NonNull
	private static JsonObject partJson( int height, char fill )
	{
		return partJson( height, fill, ( List< String > ) null );
	}
	
	@NonNull
	private static JsonObject layoutJson( int dimX, int dimZ, int height, List< List< ResourceLocation > > parts )
	{
		JsonObject json = new JsonObject( );
		json.addProperty( "palette", PALETTE_ID.toString( ) );
		json.addProperty( "track_rules", RULES_ID.toString( ) );
		json.addProperty( "dimx", dimX );
		json.addProperty( "dimz", dimZ );
		json.addProperty( "height", height );
		
		JsonArray grid = new JsonArray( );
		for( List< ResourceLocation > column : parts )
		{
			JsonArray jsonColumn = new JsonArray( );
			for( ResourceLocation part : column ) jsonColumn.add( part.toString( ) );
			grid.add( jsonColumn );
		}
		json.add( "parts", grid );
		return json;
	}
	
	@NonNull
	private static JsonObject trackRulesJson( )
	{
		JsonObject json = new JsonObject( );
		json.addProperty( "rail_y", 0 );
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
	
	@NonNull
	private static JsonElement readResource( @NonNull String path ) throws IOException
	{
		try( InputStream stream = StationDataCodecTest.class.getResourceAsStream( path ) )
		{
			assertNotNull( stream, "Missing test resource " + path );
			return JsonParser.parseReader( new InputStreamReader( stream, StandardCharsets.UTF_8 ) );
		}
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
