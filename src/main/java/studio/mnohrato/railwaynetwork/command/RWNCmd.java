package studio.mnohrato.railwaynetwork.command;

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;
import org.jetbrains.annotations.NotNull;
import studio.mnohrato.railwaynetwork.RailwayNetwork;
import studio.mnohrato.railwaynetwork.command.sub.DebugSubCmd;

import java.util.function.Predicate;

@Mod.EventBusSubscriber(
	modid = RailwayNetwork.MOD_ID
)
public class RWNCmd
{
	public static final Predicate< CommandSourceStack > OPERATOR = source -> source.hasPermission( 2 );
	
	@SubscribeEvent
	public static void onRegisterCommand( @NotNull RegisterCommandsEvent event )
	{
		CommandDispatcher< CommandSourceStack > dispatcher = event.getDispatcher( );
		dispatcher.register( Commands.literal( "railwaynetwork" ).requires( OPERATOR ).then( DebugSubCmd.build( ) ) );
	}
}
