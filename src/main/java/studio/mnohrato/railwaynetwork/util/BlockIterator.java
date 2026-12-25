package studio.mnohrato.railwaynetwork.util;

import net.minecraft.core.BlockPos;
import org.jetbrains.annotations.NotNull;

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
	
	/// From `min` to `max`
	@NotNull
	public static BlockIterator range( @NotNull BlockPos min, @NotNull BlockPos max )
	{
		return new BlockIterator( min, max );
	}
	
	/// From `start` to `start + ( xL-1, yL-1, zL-1 )`
	@NotNull
	public static BlockIterator from( @NotNull BlockPos start, int xL, int yL, int zL )
	{
		return new BlockIterator( start, xL, yL, zL );
	}
	
	/// From `( 0, 0, 0 )` to `( xL-1, yL-1, zL-1 )`
	@NotNull
	public static BlockIterator diff( int xL, int yL, int zL )
	{
		return new BlockIterator( xL, yL, zL );
	}
	
	@FunctionalInterface
	public interface XYZConsumer
	{
		void accept( int x, int y, int z );
	}
	
	public void iter( XYZConsumer consumer )
	{
		for( int x = min.getX( ); x <= max.getX( ); x++ )
			for( int y = min.getY( ); y <= max.getY( ); y++ )
				for( int z = min.getZ( ); z <= max.getZ( ); z++ )
					consumer.accept( x, y, z );
	}
}