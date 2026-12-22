package studio.mnohrato.railwaynetwork.station;

import java.util.Objects;

import net.minecraft.world.level.block.state.BlockState;

/// One alternative in a weighted palette entry.
public record WeightedBlockState( BlockState state, int weight )
{
	public WeightedBlockState
	{
		Objects.requireNonNull( state, "state" );
		if( weight <= 0 ) throw new IllegalArgumentException( "Block weight must be positive" );
	}
}
