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
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;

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
	void partCodecRequiresChunkSizedLayers( )
	{
		StationPart valid = decode( StationPart.CODEC, partJson( 1, 'A' ) );
		assertEquals( 1, valid.height( ) );
		assertEquals( 'A', valid.at( 0, 0, 0 ) );
		assertEquals( StationPalette.EMPTY, valid.at( 0, 1, 0 ) );
		
		JsonObject badRow = partJson( 1, 'A' );
		badRow.getAsJsonArray( "layers" ).get( 0 ).getAsJsonArray( ).set( 0, new JsonPrimitive( ".".repeat( 15 ) ) );
		assertTrue( StationPart.CODEC.parse( JsonOps.INSTANCE, badRow ).error( ).isPresent( ) );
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
		JsonObject json = partJson( 2, 'A' );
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
	void trackRulesCodecReadsConnectableEndpoints( )
	{
		JsonObject json = trackRulesJson( );
		JsonArray narrow = new JsonArray( );
		narrow.add( endpointJson( 0, 1, 6, "xo", 1 ) );
		json.add( "narrow", narrow );
		
		StationTrackRules rules = decode( StationTrackRules.CODEC, json );
		assertEquals( Set.of( TrackGauge.STANDARD, TrackGauge.NARROW ), rules.endpoints( ).keySet( ) );
		
		List< StationTrackEndpoint > standard = rules.endpoints( ).get( TrackGauge.STANDARD );
		assertEquals( List.of( new StationTrackEndpoint( new BlockPos( 0, 0, 0 ), "xo", 0 ) ), standard );
		
		List< StationTrackEndpoint > narrowEndpoints = rules.endpoints( ).get( TrackGauge.NARROW );
		assertEquals( List.of( new StationTrackEndpoint( new BlockPos( 0, 1, 6 ), "xo", 1 ) ), narrowEndpoints );
		
		JsonObject duplicatePosition = trackRulesJson( );
		JsonArray duplicateNarrow = new JsonArray( );
		duplicateNarrow.add( endpointJson( 0, 0, 0, "zo", 0 ) );
		duplicatePosition.add( "narrow", duplicateNarrow );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, duplicatePosition ).error( ).isPresent( ) );
		
		JsonObject unknownGauge = new JsonObject( );
		JsonArray weird = new JsonArray( );
		weird.add( endpointJson( 0, 0, 0, "xo", 0 ) );
		unknownGauge.add( "broad", weird );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, unknownGauge ).error( ).isPresent( ) );
		
		JsonObject emptyGauge = new JsonObject( );
		emptyGauge.add( "standard", new JsonArray( ) );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, emptyGauge ).error( ).isPresent( ) );
		
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, new JsonObject( ) ).error( ).isPresent( ) );
	}
	
	@Test
	void trackRulesCodecRejectsMalformedEndpoints( )
	{
		JsonObject blankShape = trackRulesJson( );
		blankShape.getAsJsonArray( "standard" ).get( 0 ).getAsJsonObject( ).addProperty( "shape", " " );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, blankShape ).error( ).isPresent( ) );
		
		JsonObject negativeStraightness = trackRulesJson( );
		negativeStraightness.getAsJsonArray( "standard" ).get( 0 ).getAsJsonObject( ).addProperty( "straightness", -1 );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, negativeStraightness ).error( ).isPresent( ) );
		
		JsonObject badPosition = trackRulesJson( );
		JsonArray badPos = new JsonArray( );
		badPos.add( 0 );
		badPos.add( 0 );
		badPosition.getAsJsonArray( "standard" ).get( 0 ).getAsJsonObject( ).add( "pos", badPos );
		assertTrue( StationTrackRules.CODEC.parse( JsonOps.INSTANCE, badPosition ).error( ).isPresent( ) );
	}
	
	@Test
	void templateValidationChecksCrossResourceConstraints( )
	{
		StationTemplate template = template( 1, 1, 1, new char[] { 'A', '.' } );
		assertFalse( template.validate( ).error( ).isPresent( ) );
		
		StationTemplate wrongHeight = template( 1, 2, 1, new char[] { 'A', '.' } );
		assertTrue( wrongHeight.validate( ).error( ).isPresent( ) );
		
		StationTemplate unknownBlock = template( 1, 1, 1, new char[] { 'B', '.' } );
		assertTrue( unknownBlock.validate( ).error( ).isPresent( ) );
		
		StationTemplate outsideEndpoint = template(
			1,
			1,
			1,
			new char[] { 'A', '.' },
			decode( StationTrackRules.CODEC, trackRulesJson( 16, 0, 0 ) )
		);
		assertTrue( outsideEndpoint.validate( ).error( ).isPresent( ) );
		
		StationTrackEndpoint endpoint = new StationTrackEndpoint( new BlockPos( 0, 0, 0 ), "xo", 0 );
		StationTemplate duplicateEndpoint = template(
			1,
			1,
			1,
			new char[] { 'A', '.' },
			new StationTrackRules( Map.of( TrackGauge.STANDARD, List.of( endpoint, endpoint ) ) )
		);
		assertTrue( duplicateEndpoint.validate( ).error( ).isPresent( ) );
		
		StationTemplate noEndpoints = template( 1, 1, 1, new char[] { 'A', '.' }, new StationTrackRules( Map.of( ) ) );
		assertTrue( noEndpoints.validate( ).error( ).isPresent( ) );
	}
	
	@Test
	void codecsRoundTrip( )
	{
		RoundTrip.check( StationPalette.CODEC, decode( StationPalette.CODEC, paletteJson( ) ) );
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
		StationPart part = decode( StationPart.CODEC, partJson( 1, 'A' ) );
		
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
		StationTemplate template = template( 2, 1, 1, new char[] { 'A', '.' } );
		assertEquals( 'A', template.at( 0, 0, 0 ) );
		assertEquals( 'A', template.at( 15, 0, 0 ) );
		assertEquals( '.', template.at( 16, 0, 0 ) );
		assertEquals( StationPalette.EMPTY, template.at( -1, 0, 0 ) );
		assertEquals( StationPalette.EMPTY, template.at( 0, 1, 0 ) );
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
		}
		assertEquals( 100, nbtCount );
		
		Set< TrackGauge > gauges = rules.endpoints( ).keySet( );
		assertEquals( Set.of( TrackGauge.STANDARD ), gauges );
		List< StationTrackEndpoint > endpoints = rules.endpoints( ).get( TrackGauge.STANDARD );
		assertEquals( 12, endpoints.size( ) );
		
		Set< BlockPos > expectedPositions = new HashSet<>( );
		for( int x : new int[] { 0, 255 } )
		{
			for( int z : new int[] { 35, 50, 56, 61, 67, 82 } ) expectedPositions.add( new BlockPos( x, 1, z ) );
		}
		
		Set< BlockPos > actualPositions = new HashSet<>( );
		char trackChar = trackCharacter( layout );
		for( StationTrackEndpoint endpoint : endpoints )
		{
			BlockPos pos = endpoint.pos( );
			actualPositions.add( pos );
			assertEquals( "xo", endpoint.shape( ) );
			assertEquals( 0, endpoint.straightness( ) );
			ResourceLocation partId = layout.parts( )
				.get( pos.getX( ) / StationLayout.CHUNK_SIZE )
				.get( pos.getZ( ) / StationLayout.CHUNK_SIZE );
			StationPart part = parts.get( partId );
			assertNotNull( part );
			assertEquals(
				trackChar,
				part.at( pos.getX( ) % StationLayout.CHUNK_SIZE, pos.getY( ), pos.getZ( ) % StationLayout.CHUNK_SIZE )
			);
		}
		assertEquals( expectedPositions, actualPositions );
		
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
		assertEquals( trackChar, corner.at( 0, 1, 2 ) );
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
	
	/// Reads the built-in station palette as plain JSON (so the test does not
	/// need Create's block registry) and returns the character used for the
	/// Create standard track block.
	private static char trackCharacter( @NonNull StationLayout layout ) throws IOException
	{
		JsonObject palette = readResource(
			"/data/" + layout.palette( ).getNamespace( ) + "/railwaynetwork/palettes/" + layout.palette( ).getPath( ) + ".json"
		).getAsJsonObject( ).getAsJsonObject( "palette" );
		for( Map.Entry< String, JsonElement > entry : palette.entrySet( ) )
		{
			for( String state : entry.getValue( ).getAsJsonObject( ).keySet( ) )
			{
				if( state.equals( "create:track" ) || state.startsWith( "create:track[" ) ) return entry.getKey( ).charAt( 0 );
			}
		}
		throw new AssertionError( "Station palette has no Create track entry" );
	}
	
	/// Builds and resolves a station whose first part uses the first character
	/// and every further part uses the second character.
	@NonNull
	private static StationTemplate template( int chunkCountX, int layoutHeight, int partHeight, char[] blockChars )
	{
		return template( chunkCountX, layoutHeight, partHeight, blockChars, decode( StationTrackRules.CODEC, trackRulesJson( ) ) );
	}
	
	@NonNull
	private static StationTemplate template( int chunkCountX, int layoutHeight, int partHeight, char[] blockChars, StationTrackRules rules )
	{
		StationPalette palette = decode( StationPalette.CODEC, paletteJson( ) );
		StationLayout layout = decode(
			StationLayout.CODEC,
			layoutJson( chunkCountX, 1, layoutHeight, chunkColumns( chunkCountX, 1 ) )
		);
		
		List< List< StationPart > > parts = new java.util.ArrayList<>( );
		for( int chunkX = 0; chunkX < chunkCountX; chunkX++ )
		{
			StationPart part = decode(
				StationPart.CODEC,
				partJson( partHeight, blockChars[ Math.min( chunkX, blockChars.length - 1 ) ] )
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
	@NonNull
	private static JsonObject partJson( int height, char fill )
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
		return json;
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
		return trackRulesJson( 0, 0, 0 );
	}
	
	@NonNull
	private static JsonObject trackRulesJson( int x, int y, int z )
	{
		JsonObject json = new JsonObject( );
		JsonArray standard = new JsonArray( );
		standard.add( endpointJson( x, y, z, "xo", 0 ) );
		json.add( "standard", standard );
		return json;
	}
	
	@NonNull
	private static JsonObject endpointJson( int x, int y, int z, String shape, int straightness )
	{
		JsonObject endpoint = new JsonObject( );
		JsonArray pos = new JsonArray( );
		pos.add( x );
		pos.add( y );
		pos.add( z );
		endpoint.add( "pos", pos );
		endpoint.addProperty( "shape", shape );
		endpoint.addProperty( "straightness", straightness );
		return endpoint;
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
