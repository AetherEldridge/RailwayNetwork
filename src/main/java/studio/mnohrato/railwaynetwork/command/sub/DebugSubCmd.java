package studio.mnohrato.railwaynetwork.command.sub;

import com.mojang.brigadier.builder.LiteralArgumentBuilder;
import com.mojang.brigadier.context.CommandContext;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.commands.arguments.ResourceLocationArgument;
import net.minecraft.core.BlockPos;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.world.phys.Vec3;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.datapack.loader.StationDataLoader;
import studio.mnohrato.railwaynetwork.util.placement.Placement;

public class DebugSubCmd
{
	@NotNull
	public static LiteralArgumentBuilder< CommandSourceStack > build( )
	{
		LiteralArgumentBuilder< CommandSourceStack > debugSub = Commands.literal( "debug" );
		debugSub.then( Commands
			.literal( "place" )
			.then( Commands.literal( "station" ).then(
				Commands
					.argument( "resource", ResourceLocationArgument.id( ) )
					.suggests( ( context, builder ) -> SharedSuggestionProvider.suggest(
						StationDataLoader.DATA.keySet( ).stream( ).map( ResourceLocation::toString ),
						builder
					) )
					.executes( DebugSubCmd::placeStation ) ) ) );
		return debugSub;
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
