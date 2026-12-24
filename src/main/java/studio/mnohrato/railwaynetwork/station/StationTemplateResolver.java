package studio.mnohrato.railwaynetwork.station;

import com.mojang.serialization.DataResult;
import net.minecraft.resources.ResourceLocation;
import org.jetbrains.annotations.NotNull;

import java.util.ArrayList;
import java.util.Collections;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;

/// Joins station layouts with the chunk parts, palette and track rules they
/// reference.
///
/// The resource files intentionally have separate ids. This resolver is the
/// single place that turns those references into a usable [StationTemplate],
/// so a missing or mistyped reference fails during data loading instead of
/// during chunk generation.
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
		@NotNull Map< ResourceLocation, StationPart > parts,
		@NotNull Map< ResourceLocation, StationPalette > palettes,
		@NotNull Map< ResourceLocation, StationTrackRules > trackRules
	)
	{
		Map< ResourceLocation, StationTemplate > templates = new LinkedHashMap<>( );
		for( Map.Entry< ResourceLocation, StationLayout > entry : layouts.entrySet( ) )
		{
			ResourceLocation id = entry.getKey( );
			StationLayout layout = entry.getValue( );
			
			DataResult< StationLayout > layoutResult = layout.validate( );
			if( layoutResult.error( ).isPresent( ) )
				return DataResult.error( ( ) -> "Station layout '%s': %s".formatted( id, layoutResult.error( ).get( ).message( ) ) );
			
			StationPalette palette = palettes.get( layout.palette( ) );
			if( palette == null )
				return DataResult.error( ( ) -> "Station layout '%s' references missing palette '%s'".formatted( id, layout.palette( ) ) );
			
			StationTrackRules rules = trackRules.get( layout.trackRules( ) );
			if( rules == null )
				return DataResult.error( ( ) -> "Station layout '%s' references missing track rules '%s'".formatted( id, layout.trackRules( ) ) );
			
			List< List< StationPart > > resolvedParts = new ArrayList<>( layout.chunkCountX( ) );
			for( int chunkX = 0; chunkX < layout.chunkCountX( ); chunkX++ )
			{
				List< StationPart > column = new ArrayList<>( layout.chunkCountZ( ) );
				for( int chunkZ = 0; chunkZ < layout.chunkCountZ( ); chunkZ++ )
				{
					ResourceLocation partId = layout.parts( ).get( chunkX ).get( chunkZ );
					StationPart part = parts.get( partId );
					if( part == null )
					{
						String message = "Station layout '%s' references missing station part '%s' at chunk (%d, %d)".formatted(
							id,
							partId,
							chunkX,
							chunkZ
						);
						return DataResult.error( ( ) -> message );
					}
					column.add( part );
				}
				resolvedParts.add( column );
			}
			
			DataResult< StationTemplate > template = new StationTemplate( id, layout, palette, rules, resolvedParts ).validate( );
			if( template.error( ).isPresent( ) )
				return DataResult.error( ( ) -> template.error( ).get( ).message( ) );
			
			templates.put( id, template.getOrThrow( false, message -> { } ) );
		}
		return DataResult.success( Collections.unmodifiableMap( templates ) );
	}
}
