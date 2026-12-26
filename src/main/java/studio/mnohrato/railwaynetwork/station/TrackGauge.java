package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.Codec;
import net.minecraft.util.StringRepresentable;
import org.jetbrains.annotations.NotNull;

import java.util.Optional;

/// Track gauges that a station interface may expose.
///
/// The enum deliberately does not reference Create or another track mod. The
/// station data layer only describes which gauges are allowed at a position; the
/// placement layer is responsible for turning a gauge into actual track blocks.
public enum TrackGauge implements StringRepresentable
{
	WIDE( "wide" ),
	STANDARD( "standard" ),
	NARROW( "narrow" ),
	MONORAIL( "monorail" );
	
	public static final Codec< TrackGauge > CODEC = StringRepresentable.fromEnum( TrackGauge::values );
	
	private final String name;
	
	TrackGauge( String name )
	{
		this.name = name;
	}
	
	@NotNull
	@Override
	public String getSerializedName( )
	{
		return name;
	}
	
	/// @return the gauge whose serialized name is exactly `name`, if any
	public static Optional< TrackGauge > byName( @NotNull String name )
	{
		for( TrackGauge gauge : values( ) ) if( gauge.name.equals( name ) ) return Optional.of( gauge );
		return Optional.empty( );
	}
}
