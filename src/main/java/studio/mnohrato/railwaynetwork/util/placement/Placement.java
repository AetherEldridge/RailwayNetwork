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
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPaletteLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPartLoader;
import studio.mnohrato.railwaynetwork.station.StationLayout;
import studio.mnohrato.railwaynetwork.station.StationPalette;
import studio.mnohrato.railwaynetwork.station.StationPart;
import studio.mnohrato.railwaynetwork.station.WeightedBlockState;

import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;

public class Placement
{
	public static boolean station( LevelWriter level, StationLayout station, @NotNull BlockPos ori )
	{
		if( station == null ) return false;
		boolean succeeded = true;
		StationPalette palette = StationPaletteLoader.DATA.get( station.palette( ) );
		BlockPos.MutableBlockPos mutable = ori.mutable( );
		for( int cx = 0; cx < station.chunkCountX( ); cx++ )
		{
			for( int cz = 0; cz < station.chunkCountZ( ); cz++ )
			{
				mutable = mutable.set( ori.getX( ) + cx * 16, ori.getY( ), ori.getZ( ) + cz * 16 );
				Optional< ResourceLocation > part = station.partAt( cx, cz );
				if( part.isEmpty( ) ) continue;
				boolean success = part( level, StationPartLoader.DATA.get( part.get( ) ), palette, mutable.immutable( ) );
				if( !success ) succeeded = false;
			}
		}
		return succeeded;
	}
	
	public static boolean part( LevelWriter level, StationPart part, StationPalette palette, @NotNull BlockPos ori )
	{
		if( part == null ) return false;
		boolean succeeded = true;
		BlockPos.MutableBlockPos mutable = ori.mutable( );
		
		RandomSource random = null;
		if( level instanceof ServerLevel sl ) random = sl.getRandom( );
		else if( level instanceof WorldGenLevel wgl ) random = wgl.getRandom( );
		
		for( int x = 0; x < 16; x++ )
		{
			for( int z = 0; z < 16; z++ )
			{
				for( int y = 0; y < part.height( ); y++ )
				{
					mutable = mutable.set( ori.getX( ) + x, ori.getY( ) + y, ori.getZ( ) + z );
					
					if( level instanceof ServerLevel sl && !sl.isLoaded( mutable ) ) continue;
					
					char c = part.at( x, y, z );
					BlockState blockState;
					if( c == ' ' )
					{
						blockState = Blocks.AIR.defaultBlockState( );
					}
					else
					{
						List< WeightedBlockState > weightedBlockStates = palette.palette( ).get( c );
						if( weightedBlockStates.isEmpty( ) ) continue;
						if( weightedBlockStates.size( ) == 1 || random == null ) blockState = weightedBlockStates.get( 0 ).state( );
						else blockState = palette.sample( c, random );
						if( blockState.is( Blocks.STRUCTURE_VOID ) || blockState.is( Blocks.BARRIER ) ) continue;
					}
					level.setBlock( mutable, blockState, Block.UPDATE_CLIENTS );
				}
			}
		}
		return succeeded;
	}
}
