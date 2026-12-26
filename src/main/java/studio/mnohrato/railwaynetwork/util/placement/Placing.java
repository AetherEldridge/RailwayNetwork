package studio.mnohrato.railwaynetwork.util.placement;

import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.util.RandomSource;
import net.minecraft.world.level.Level;
import net.minecraft.world.level.LevelAccessor;
import net.minecraft.world.level.WorldGenLevel;
import net.minecraft.world.level.block.Block;
import net.minecraft.world.level.block.Blocks;
import net.minecraft.world.level.block.entity.BlockEntity;
import net.minecraft.world.level.block.state.BlockState;
import org.jetbrains.annotations.NotNull;
import org.jetbrains.annotations.Nullable;
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPaletteLoader;
import studio.mnohrato.railwaynetwork.datapack.loader.StationPartLoader;
import studio.mnohrato.railwaynetwork.station.StationLayout;
import studio.mnohrato.railwaynetwork.station.StationPalette;
import studio.mnohrato.railwaynetwork.station.StationPart;
import studio.mnohrato.railwaynetwork.util.BlockIterator;

import java.util.Optional;
import java.util.concurrent.atomic.AtomicBoolean;
import java.util.concurrent.atomic.AtomicReference;

public class Placing
{
	public static boolean station( LevelAccessor level, StationLayout station, @NotNull BlockPos ori )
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
	
	public static boolean part( LevelAccessor level, StationPart part, StationPalette palette, @NotNull BlockPos ori )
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
			
			BlockState blockState = getBlockState( palette, part.at( x, y, z ), random );
			if( blockState == null ) return;
			
			level.setBlock( mutable, blockState, Block.UPDATE_CLIENTS );
			
			if( part.nbts( ).isEmpty( ) ) return;
			CompoundTag nbt = part.nbts( ).get( new BlockPos( x, y, z ) );
			if( nbt == null ) return;
			
			if( !blockState.hasBlockEntity( ) )
			{
				RailwayNetwork.LOGGER.warn(
					"Station part has NBT at local ({}, {}, {}) but block {} has no block entity",
					x,
					y,
					z,
					blockState
				);
				succeeded.set( false );
				return;
			}
			
			if( !attachNBT( level, mutable, blockState, nbt ) ) succeeded.set( false );
		} );
		
		return succeeded.get( );
	}
	
	@Nullable
	private static BlockState getBlockState( StationPalette palette, char symbol, RandomSource random )
	{
		if( palette == null ) return null;
		
		try
		{
			BlockState blockState = palette.sample( symbol, random );
			if( blockState.is( Blocks.STRUCTURE_VOID ) || blockState.is( Blocks.BARRIER ) ) return null;
			return blockState;
		}
		catch( IllegalArgumentException | IllegalStateException ignored )
		{
			return null;
		}
	}
	
	private static boolean attachNBT( @NotNull LevelAccessor level, BlockPos.MutableBlockPos pos, @NotNull BlockState blockState, @NotNull CompoundTag nbt )
	{
		BlockEntity blockEntity = level.getBlockEntity( pos );
		if( blockEntity == null )
		{
			RailwayNetwork.LOGGER.warn( "Failed to create block entity at {}", pos );
			return false;
		}
		
		try
		{
			blockEntity.load( nbt );
		}
		catch( RuntimeException exception )
		{
			RailwayNetwork.LOGGER.warn( "Failed to attach NBT at {}: ", pos, exception );
			return false;
		}
		
		blockEntity.setChanged( );
		if( level instanceof Level actualLevel ) actualLevel.sendBlockUpdated( pos, blockState, blockState, Block.UPDATE_CLIENTS );
		return true;
	}
}
