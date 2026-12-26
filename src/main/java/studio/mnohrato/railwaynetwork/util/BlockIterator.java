package studio.mnohrato.railwaynetwork.util;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.NotNull;

/// This iterator is used to simplify three-layer traversal and
/// also makes it easier to adjust and add traversal directions for
/// rotation and mirroring later.
@SuppressWarnings(
	value = "unused"
)
public class BlockIterator
{
	private final BlockPos min;
	private final BlockPos max;
	
	private BlockIterator( @NotNull BlockPos min, @NotNull BlockPos max )
	{
		this.min = min;
		this.max = max;
	}
	
	private BlockIterator( BlockPos start, int xL, int yL, int zL )
	{
		this( start, new BlockPos( start.getX( ) + xL - 1, start.getY( ) + yL - 1, start.getZ( ) + zL - 1 ) );
	}
	
	private BlockIterator( int xL, int yL, int zL )
	{
		this( new BlockPos( 0, 0, 0 ), xL, yL, zL );
	}
	
	@FunctionalInterface
	public interface XYZConsumer
	{
		void accept( int x, int y, int z );
	}
	
	/// #### Specify coordinate minimum and maximum vertices
	///
	/// All coordinate components of `max` cannot be less than those of `min`; otherwise, the iterator will not traverse any blocks.
	///
	/// The three coordinate components in [XYZConsumer] given by the iterator are absolute coordinates,
	/// showing the real position in the current dimension.
	@NotNull
	public static BlockIterator diagonal( @NotNull BlockPos min, @NotNull BlockPos max )
	{
		return new BlockIterator( min, max );
	}
	
	/// #### Specify coordinate minimum vertex and lengths of three sides
	///
	/// All three sides must be positive numbers; otherwise, the iterator will not traverse any blocks.
	///
	/// The three coordinate components in [XYZConsumer] given by the iterator are absolute coordinates,
	/// showing the real position in the current dimension.
	@NotNull
	public static BlockIterator from( @NotNull BlockPos start, int xL, int yL, int zL )
	{
		return new BlockIterator( start, xL, yL, zL );
	}
	
	/// #### Specify the three side lengths, without the starting point
	///
	/// All three sides must be positive numbers; otherwise, the iterator will not traverse any blocks.
	///
	/// The three coordinate components in [XYZConsumer] given by the iterator are relative coordinates,
	/// only showing the offset relative to the actual starting point.
	@NotNull
	public static BlockIterator diff( int xL, int yL, int zL )
	{
		return new BlockIterator( xL, yL, zL );
	}
	
	public void iter( XYZConsumer consumer )
	{
		for( int x = min.getX( ); x <= max.getX( ); x++ )
			for( int y = min.getY( ); y <= max.getY( ); y++ )
				for( int z = min.getZ( ); z <= max.getZ( ); z++ )
					consumer.accept( x, y, z );
	}
}