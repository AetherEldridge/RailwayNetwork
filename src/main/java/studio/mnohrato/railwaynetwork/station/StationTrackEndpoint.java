package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import com.mojang.serialization.DataResult;
import com.mojang.serialization.codecs.RecordCodecBuilder;
import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.NotNull;

import java.util.List;
import java.util.Objects;

/// One track cell on the outside of a station that another railway may connect to.
///
/// The position uses station-local coordinates. The converter only emits track
/// cells on the original structure bounding box, so the endpoint is always on
/// the boundary where a line leaving the station can attach. `shape` is the
/// serialized value of the track block's `shape` property and `straightness` is
/// the relative weight used by route planning (the converter writes `0`).
///
/// The endpoint is an interface description only. The actual track block and
/// its block-entity data live in the corresponding [StationPart], which is
/// placed together with the rest of the station.
public record StationTrackEndpoint( BlockPos pos, String shape, int straightness )
{
	private static final Codec< BlockPos > POSITION_CODEC = Codec.INT.listOf( ).comapFlatMap(
		StationTrackEndpoint::parsePosition,
		pos -> List.of( pos.getX( ), pos.getY( ), pos.getZ( ) )
	);
	
	private static final Codec< String > SHAPE_CODEC = Codec.STRING.comapFlatMap(
		shape -> shape.isBlank( ) ? DataResult.error( ( ) -> "Track endpoint shape must not be blank" ) : DataResult.success( shape ),
		shape -> shape
	);
	
	public static final Codec< StationTrackEndpoint > CODEC = RecordCodecBuilder.create( instance -> instance.group(
		POSITION_CODEC.fieldOf( "pos" ).forGetter( StationTrackEndpoint::pos ),
		SHAPE_CODEC.fieldOf( "shape" ).forGetter( StationTrackEndpoint::shape ),
		Codec.intRange( 0, Integer.MAX_VALUE ).fieldOf( "straightness" ).forGetter( StationTrackEndpoint::straightness )
	).apply( instance, StationTrackEndpoint::new ) );
	
	public StationTrackEndpoint
	{
		Objects.requireNonNull( pos, "pos" );
		Objects.requireNonNull( shape, "shape" );
	}
	
	@NotNull
	private static DataResult< BlockPos > parsePosition( @NotNull List< Integer > values )
	{
		if( values.size( ) != 3 ) return DataResult.error( ( ) -> "Expected [x, y, z] but got " + values.size( ) + " values" );
		return DataResult.success( new BlockPos( values.get( 0 ), values.get( 1 ), values.get( 2 ) ) );
	}
}
