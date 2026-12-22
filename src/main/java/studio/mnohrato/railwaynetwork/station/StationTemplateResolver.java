package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.DataResult;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.Map;

/// Joins station layouts with the palette and track rules they reference.
///
/// The three resource files intentionally have separate ids. This resolver is
/// the single place that turns those references into a usable
/// [StationTemplate], so a missing or mistyped reference fails during data
/// loading instead of during chunk generation.
public final class StationTemplateResolver
{
	private StationTemplateResolver( )
	{
	}
	
	@SuppressWarnings(
		value = "OptionalGetWithoutIsPresent"
	)
	public static DataResult< Map< ResourceLocation, StationTemplate > > resolve(
		@NotNull Map< ResourceLocation, StationLayout > layouts,
		Map< ResourceLocation, StationPalette > palettes,
		Map< ResourceLocation, StationTrackRules > trackRules
	)
	{
		Map< ResourceLocation, StationTemplate > templates = new LinkedHashMap<>( );
		for( Map.Entry< ResourceLocation, StationLayout > entry : layouts.entrySet( ) )
		{
			ResourceLocation id = entry.getKey( );
			StationLayout layout = entry.getValue( );
			
			StationPalette palette = palettes.get( layout.palette( ) );
			if( palette == null )
				return DataResult.error( ( ) -> "Station layout '%s' references missing palette '%s'".formatted( id, layout.palette( ) ) );
			
			StationTrackRules rules = trackRules.get( layout.trackRules( ) );
			if( rules == null )
				return DataResult.error( ( ) -> "Station layout '%s' references missing track rules '%s'".formatted( id, layout.trackRules( ) ) );
			
			DataResult< StationTemplate > template = new StationTemplate( id, layout, palette, rules ).validate( );
			if( template.error( ).isPresent( ) )
				return DataResult.error( ( ) -> template.error( ).get( ).message( ) );
			
			templates.put( id, template.getOrThrow( false, message -> { } ) );
		}
		return DataResult.success( Collections.unmodifiableMap( templates ) );
	}
}
