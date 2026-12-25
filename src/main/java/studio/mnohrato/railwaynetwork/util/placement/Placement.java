package studio.mnohrato.railwaynetwork.util.placement;

import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.LevelWriter;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPaletteLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPartLoader;
import studio.mnohrato.railwaynetwork.station.StationLayout;
import studio.mnohrato.railwaynetwork.station.StationPalette;
import studio.mnohrato.railwaynetwork.station.StationPart;
import studio.mnohrato.railwaynetwork.station.WeightedBlockState;
import studio.mnohrato.railwaynetwork.util.BlockIterator;

import java.util.List;
import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class Placement
{
	public static boolean station( LevelWriter level, StationLayout station, @NotNull BlockPos ori )
	{
		if( station == null ) return false;
		AtomicBoolean succeeded = new AtomicBoolean( true );
		StationPalette palette = StationPaletteLoader.DATA.get( station.palette( ) );
		AtomicReference< BlockPos.MutableBlockPos > mutable = new AtomicReference<>( ori.mutable( ) );
		
		BlockIterator.diff( station.chunkCountX( ), 1, station.chunkCountZ( ) ).iter( ( x, y, z ) -> {
			
			mutable.get( ).set( ori.getX( ) + x * 16, ori.getY( ), ori.getZ( ) + z * 16 );
			Optional< ResourceLocation > part = station.partAt( x, z );
			if( part.isEmpty( ) ) return;
			boolean partSucceeded = part( level, StationPartLoader.DATA.get( part.get( ) ), palette, mutable.get( ).immutable( ) );
			if( !partSucceeded ) succeeded.set( false );
			
		} );
		
		return succeeded.get( );
	}
	
	public static boolean part( LevelWriter level, StationPart part, StationPalette palette, @NotNull BlockPos ori )
	{
		if( part == null ) return false;
		AtomicBoolean succeeded = new AtomicBoolean( true );
		BlockPos.MutableBlockPos mutable = ori.mutable( );
		
		RandomSource random;
		if( level instanceof ServerLevel sl ) random = sl.getRandom( );
		else if( level instanceof WorldGenLevel wgl ) random = wgl.getRandom( );
		else random = null;
		
		BlockIterator.diff( 16, part.height( ), 16 ).iter( ( x, y, z ) -> {
			
			mutable.set( ori.getX( ) + x, ori.getY( ) + y, ori.getZ( ) + z );
			
			if( level instanceof ServerLevel sl && !sl.isLoaded( mutable ) )
			{
				succeeded.set( false );
				return;
			}
			
			char c = part.at( x, y, z );
			BlockState blockState;
			if( c != ' ' )
			{
				List< WeightedBlockState > weightedBlockStates = palette.palette( ).get( c );
				if( weightedBlockStates.isEmpty( ) ) return;
				if( weightedBlockStates.size( ) == 1 || random == null ) blockState = weightedBlockStates.get( 0 ).state( );
				else blockState = palette.sample( c, random );
				
				if( blockState.is( Blocks.STRUCTURE_VOID ) || blockState.is( Blocks.BARRIER ) ) return;
			}
			else
			{
				blockState = Blocks.AIR.defaultBlockState( );
			}
			level.setBlock( mutable, blockState, Block.UPDATE_CLIENTS );
			
		} );
		
		return succeeded.get( );
	}
}
