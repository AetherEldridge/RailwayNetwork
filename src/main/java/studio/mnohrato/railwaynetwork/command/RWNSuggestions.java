package studio.mnohrato.railwaynetwork.command;

import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.SharedSuggestionProvider;
import net.minecraft.resources.ResourceLocation;
import studio.mnohrato.railwaynetwork.datapack.loader.StationDataLoader;

public class RWNSuggestions
{
	public static final SuggestionProvider< CommandSourceStack > STATION_DATA = ( context, builder ) -> SharedSuggestionProvider.suggest(
		StationDataLoader.DATA.keySet( ).stream( ).map( ResourceLocation::toString ),
		builder
	);
}
