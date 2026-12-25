package studio.mnohrato.railwaynetwork.command.sub;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.commands.arguments.coordinates.BlockPosArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.nbt.CompoundTag;
import net.minecraft.nbt.NbtIo;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.level.levelgen.structure.templatesystem.StructureTemplate;
import net.minecraft.world.phys.Vec3;
import net.minecraftforge.fml.loading.FMLPaths;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.command.RWNSuggestions;
import studio.mnohrato.railwaynetwork.datapack.loader.StationDataLoader;
import studio.mnohrato.railwaynetwork.util.placement.Placement;

import java.io.File;
import java.io.IOException;
import java.nio.file.Path;

public class DebugSubCmd
{
	
	@NotNull
	public static LiteralArgumentBuilder< CommandSourceStack > build( )
	{
		return Commands
			.literal( "debug" )
			.then( Commands
				.literal( "place" )
				.then( Commands
					.literal( "station" )
					.then( Commands
						.argument( "resource", ResourceLocationArgument.id( ) )
						.suggests( RWNSuggestions.STATION_DATA )
						.executes( DebugSubCmd::placeStation ) ) ) )
			.then( Commands
				.literal( "export" )
				.then( Commands
					.argument( "start", BlockPosArgument.blockPos( ) )
					.then( Commands
						.argument( "end", BlockPosArgument.blockPos( ) )
						.then( Commands
							.argument( "name", ResourceLocationArgument.id( ) )
							.executes( DebugSubCmd::exportStructure ) ) ) ) );
	}
	
	private static int exportStructure( CommandContext< CommandSourceStack > context )
	{
		BlockPos start = BlockPosArgument.getBlockPos( context, "start" );
		BlockPos end = BlockPosArgument.getBlockPos( context, "end" );
		ResourceLocation name = ResourceLocationArgument.getId( context, "name" );
		ServerPlayer player = context.getSource( ).getPlayer( );
		
		BlockPos min = new BlockPos( Math.min( start.getX( ), end.getX( ) ), Math.min( start.getY( ), end.getY( ) ), Math.min( start.getZ( ), end.getZ( ) ) );
		BlockPos max = new BlockPos( Math.max( start.getX( ), end.getX( ) ), Math.max( start.getY( ), end.getY( ) ), Math.max( start.getZ( ), end.getZ( ) ) );
		
		ServerLevel serverLevel = context.getSource( ).getLevel( );
		StructureTemplate template = serverLevel.getStructureManager( ).getOrCreate( name );
		
		BlockPos size = new BlockPos( max.getX( ) - min.getX( ) + 1, max.getY( ) - min.getY( ) + 1, max.getZ( ) - min.getZ( ) + 1 );
		template.fillFromWorld( serverLevel, min, size, true, null );
		
		CompoundTag saved = template.save( new CompoundTag( ) );
		
		Path path = FMLPaths.GAMEDIR.get( ).resolve( "local/%s/%s.nbt".formatted( name.getNamespace( ), name.getPath( ) ) );
		try
		{
			File file = path.toFile( );
			if( !file.exists( ) )
			{
				boolean succeed = file.getParentFile( ).mkdirs( );
				if( !succeed ) RailwayNetwork.LOGGER.warn( "MKDIR failed." );
			}
			NbtIo.writeCompressed( saved, file );
			if( player != null ) player.sendSystemMessage( Component.literal( "Successfully saved the structure!" ) );
		}
		catch( IOException ioEx )
		{
			RailwayNetwork.LOGGER.warn( "Cannot save to file: {}", path );
			RailwayNetwork.LOGGER.warn( "Exception: ", ioEx );
			if( player != null ) player.sendSystemMessage( Component.literal( "Failed to save the structure!" ) );
			return 1;
		}
		return 0;
	}
	
	private static int placeStation( @NotNull CommandContext< CommandSourceStack > context )
	{
		Vec3 pos = context.getSource( ).getPosition( );
		BlockPos blockPos = new BlockPos( ( int )pos.x, ( int )pos.y, ( int )pos.z );
		ServerLevel level = context.getSource( ).getLevel( );
		
		ResourceLocation resource = ResourceLocationArgument.getId( context, "resource" );
		
		return Placement.station( level, StationDataLoader.DATA.get( resource ), blockPos ) ? 0 : 1;
	}
}
