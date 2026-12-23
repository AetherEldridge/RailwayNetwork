#!/usr/bin/env python3
"""

===============================================================================
Haven't found a way to save block entity properties from within the game yet,
so this script can't handle block entities in NBT files for now.
===============================================================================

Convert a Minecraft structure NBT file into station template JSON.

The three generated documents match the serialization formats used by the
``studio.mnohrato.railwaynetwork.station`` package:

* the station layout (character layers),
* the station palette (character -> weighted block states), and
* the station track rules (rail height + gauge-eligibility matrix).

Track blocks are removed from the layout and written to the track rules file.
The station is padded in X/Z to the next chunk boundary, but its Y size is kept
unchanged. The converter is intentionally deterministic: palette characters are
assigned in sorted block-state order.

Example:
    python nbt_to_station_json.py station_1_256_28_87.nbt --id station_1

The output files are written below ``<nbt-dir>/generated`` by default:

    station_1.json
    station_1/palette.json
    station_1/track_rules.json

The generated resource ids are:

    railwaynetwork:station_1                         (layout)
    railwaynetwork:station_1/palette                 (palette)
    railwaynetwork:station_1/track_rules             (track rules)

The JSON format cannot preserve block-entity NBT or entities. They are reported
and otherwise ignored.
"""

from __future__ import annotations

import argparse
import json
import nbtlib
import re
import sys
from collections import Counter
from pathlib import Path
from typing import Iterable, Iterator, Any

CHUNK_SIZE = 16

AIR_CHAR = "."
AIR_BLOCK_NAMES = frozenset(
	{
		"minecraft:air", "minecraft:cave_air", "minecraft:void_air",
	}
)

GAUGE_CHARS = {
	"wide": "W", "standard": "S", "narrow": "N",
}

DEFAULT_NAMESPACE = "railwaynetwork"
DEFAULT_NOOP_BLOCKS = ("minecraft:barrier", "minecraft:structure_void")
DEFAULT_TRACK_BLOCKS = ("create:track=standard",)

# '.' is reserved for air, so it is not in this pool. Quotes and backslashes are
# also omitted so that the generated matrices stay easy to read and paste.
_PREFERRED_CHARS = ("0123456789"
                    "ABCDEFGHIJKLMNOPQRSTUVWXYZ"
                    "abcdefghijklmnopqrstuvwxyz"
                    "!#$%&()*+,-/:;<=>?@[]^_{|}~")

_NAMESPACE_RE = re.compile( r"[a-z0-9_.-]+" )
_PATH_RE = re.compile( r"[a-z0-9/._-]+" )


class ConversionError( ValueError ):
	"""An input or output value cannot be represented in station JSON."""


def default_station_id( path: Path, size: tuple[ int, int, int ] ) -> str:
	"""Derive the station id from a name such as ``station_1_256_28_87``."""
	stem = path.stem
	suffix = f"_{size[ 0 ]}_{size[ 1 ]}_{size[ 2 ]}"
	if stem.endswith( suffix ) and len( stem ) > len( suffix ):
		return stem[ : -len( suffix ) ]
	return stem


def validate_resource_id( namespace: str, station_id: str ) -> None:
	if not _NAMESPACE_RE.fullmatch( namespace ):
		raise ConversionError(
			f"Invalid namespace {namespace!r}; expected [a-z0-9_.-]+"
		)
	if not _PATH_RE.fullmatch( station_id ):
		raise ConversionError(
			f"Invalid station id {station_id!r}; expected [a-z0-9/._-]+"
		)
	segments = station_id.split( "/" )
	if any( segment in { "", ".", ".." } for segment in segments ):
		raise ConversionError( f"Station id {station_id!r} contains an invalid path segment" )


def iter_characters( ) -> Iterator[ str ]:
	"""Yield the reserved-safe character pool used by the layout palette."""
	seen: set[ str ] = set( )
	for character in _PREFERRED_CHARS:
		if character in { " ", AIR_CHAR } or character.isspace( ):
			continue
		if character not in seen:
			seen.add( character )
			yield character

	# The Java format accepts any non-whitespace BMP char. This fallback keeps
	# the converter usable for palettes larger than the printable ASCII set.
	for codepoint in range( 0x4E00, 0xA000 ):
		character = chr( codepoint )
		if 0xD800 <= codepoint <= 0xDFFF or character.isspace( ):
			continue
		if character not in seen:
			seen.add( character )
			yield character


def block_state_string( palette_entry: Any ) -> str:
	"""Serialize one structure palette entry in command block-state syntax."""
	name = str( palette_entry[ "Name" ] )
	properties = palette_entry.get( "Properties" )
	if not properties:
		return name

	serialized = ",".join(
		f"{key}={str( value )}" for key, value in sorted( properties.items( ), key=lambda item: str( item[ 0 ] ) )
	)
	return f"{name}[{serialized}]"


def structure_size( root: Any ) -> tuple[ int, int, int ]:
	if "size" not in root:
		raise ConversionError( "NBT root has no 'size' tag" )
	size = tuple( int( value ) for value in root[ "size" ] )
	if len( size ) != 3:
		raise ConversionError( f"Expected a 3-element size, got {size!r}" )
	if any( value <= 0 for value in size ):
		raise ConversionError( f"Structure size must be positive, got {size!r}" )
	return size  # type: ignore[return-value]


def parse_track_blocks( values: Iterable[ str ] ) -> dict[ str, str ]:
	mapping: dict[ str, str ] = { }
	for value in values:
		if "=" in value:
			block_name, gauge = value.rsplit( "=", 1 )
		else:
			block_name, gauge = value, "standard"
		block_name = block_name.strip( )
		gauge = gauge.strip( )
		if not block_name:
			raise ConversionError( f"Invalid --track-block value {value!r}" )
		if gauge not in GAUGE_CHARS:
			raise ConversionError(
				f"Unknown gauge {gauge!r} for {block_name!r}; "
				f"expected one of {', '.join( GAUGE_CHARS )}"
			)
		if block_name in mapping and mapping[ block_name ] != gauge:
			raise ConversionError(
				f"Track block {block_name!r} was assigned both {mapping[ block_name ]!r} and {gauge!r}"
			)
		mapping[ block_name ] = gauge
	return mapping


def load_structure( path: Path ) -> Any:
	try:
		return nbtlib.load( path )
	except Exception as exception:  # nbtlib raises several exception types
		raise ConversionError( f"Could not read NBT file {path}: {exception}" ) from exception


def convert_structure(
		root: Any, *, namespace: str, station_id: str, empty_mode: str, noop_blocks: set[ str ], noop_mode: str, track_blocks: dict[ str, str ], ) -> dict[ str, Any ]:
	width, height, depth = structure_size( root )
	if "palette" not in root or "blocks" not in root:
		raise ConversionError( "NBT root must contain 'palette' and 'blocks' tags" )

	palette_entries = root[ "palette" ]
	if not palette_entries:
		raise ConversionError( "Structure palette is empty" )

	palette_names: list[ str ] = [ ]
	palette_states: list[ str ] = [ ]
	for entry in palette_entries:
		name = str( entry[ "Name" ] )
		palette_names.append( name )
		palette_states.append( block_state_string( entry ) )

	width_padded = (width + CHUNK_SIZE - 1) // CHUNK_SIZE * CHUNK_SIZE
	depth_padded = (depth + CHUNK_SIZE - 1) // CHUNK_SIZE * CHUNK_SIZE

	normal_cells: list[ tuple[ int, int, int, str ] ] = [ ]
	explicit_air_cells: list[ tuple[ int, int, int ] ] = [ ]
	noop_cells: list[ tuple[ int, int, int ] ] = [ ]
	track_cells: list[ tuple[ int, int, int, str ] ] = [ ]
	normal_states: set[ str ] = set( )
	noop_counts: Counter[ str ] = Counter( )
	block_entity_counts: Counter[ str ] = Counter( )
	track_block_entity_count = 0
	seen_positions: set[ tuple[ int, int, int ] ] = set( )

	for block in root[ "blocks" ]:
		state_index = int( block[ "state" ] )
		if not 0 <= state_index < len( palette_entries ):
			raise ConversionError(
				f"Block references palette index {state_index}, but palette has "
				f"{len( palette_entries )} entries"
			)

		position = tuple( int( value ) for value in block[ "pos" ] )
		if len( position ) != 3:
			raise ConversionError( f"Expected 3 block coordinates, got {position!r}" )
		x, y, z = position
		if not (0 <= x < width and 0 <= y < height and 0 <= z < depth):
			raise ConversionError(
				f"Block position {(x, y, z)} is outside structure size {(width, height, depth)}"
			)
		if position in seen_positions:
			raise ConversionError( f"Duplicate block position {position}" )
		seen_positions.add( position )

		block_name = palette_names[ state_index ]
		state = palette_states[ state_index ]
		has_nbt = "nbt" in block
		if has_nbt:
			block_entity_counts[ block_name ] += 1

		if block_name in track_blocks:
			track_cells.append( (x, y, z, block_name) )
			if has_nbt:
				track_block_entity_count += 1
		elif block_name in noop_blocks:
			noop_cells.append( (x, y, z) )
			noop_counts[ block_name ] += 1
		elif block_name in AIR_BLOCK_NAMES:
			explicit_air_cells.append( (x, y, z) )
		else:
			normal_cells.append( (x, y, z, state) )
			normal_states.add( state )

	if not track_cells:
		raise ConversionError(
			"No track blocks were found. The station track rules format requires "
			"at least one track cell."
		)

	track_ys = sorted( { y for x, y, z, name in track_cells } )
	if len( track_ys ) != 1:
		raise ConversionError(
			"Track blocks were found at multiple Y levels "
			f"{track_ys}. The current StationTrackRules format only supports one rail_y."
		)
	rail_y = track_ys[ 0 ]

	used_gauges = sorted( { track_blocks[ name ] for x, y, z, name in track_cells } )
	gauge_chars = { gauge: GAUGE_CHARS[ gauge ] for gauge in used_gauges }

	include_air = empty_mode == "air" or noop_mode == "air" or bool( explicit_air_cells )
	state_order = sorted( normal_states )
	character_iterator = iter_characters( )
	state_to_char: dict[ str, str ] = { }
	char_to_state: dict[ str, str ] = { }

	if include_air:
		char_to_state[ AIR_CHAR ] = "minecraft:air"

	for state in state_order:
		try:
			character = next( character_iterator )
		except StopIteration as exception:
			raise ConversionError(
				"The structure contains too many distinct block states for the "
				"single-character station palette."
			) from exception
		state_to_char[ state ] = character
		char_to_state[ character ] = state

	# Build the layout grid. Cells outside the original NBT volume are padding
	# and must remain no-op (space), never air.
	fill_character = AIR_CHAR if empty_mode == "air" else " "
	grid: list[ list[ list[ str ] ] ] = [ ]
	for _y in range( height ):
		layer: list[ list[ str ] ] = [ ]
		for z in range( depth_padded ):
			if z < depth:
				row = [ fill_character ] * width + [ " " ] * (width_padded - width)
			else:
				row = [ " " ] * width_padded
			layer.append( row )
		grid.append( layer )

	for x, y, z in noop_cells:
		grid[ y ][ z ][ x ] = AIR_CHAR if noop_mode == "air" else " "
	for x, y, z in explicit_air_cells:
		grid[ y ][ z ][ x ] = AIR_CHAR
	for x, y, z, state in normal_cells:
		grid[ y ][ z ][ x ] = state_to_char[ state ]
	for x, y, z, name in track_cells:
		grid[ y ][ z ][ x ] = AIR_CHAR if empty_mode == "air" else " "

	layers = [ [ "".join( row ) for row in layer ] for layer in grid ]

	track_rows: list[ list[ str ] ] = [ [ " " ] * width_padded for _ in range( depth_padded ) ]
	for x, y, z, name in track_cells:
		if y != rail_y:
			raise ConversionError( f"Internal error: track at unexpected Y {y}" )
		track_rows[ z ][ x ] = gauge_chars[ track_blocks[ name ] ]

	palette_document = {
		"palette": { character: { state: 1 } for character, state in char_to_state.items( ) }
	}
	layout_document = {
		"palette": f"{namespace}:{station_id}/palette", "track_rules": f"{namespace}:{station_id}/track_rules", "layers": layers,
	}
	track_rules_document = {
		"rail_y": rail_y, "rows": [ "".join( row ) for row in track_rows ], "gauges": { gauge_chars[ gauge ]: [ gauge ] for gauge in used_gauges },
	}

	validate_documents(
		layout_document=layout_document, palette_document=palette_document, track_rules_document=track_rules_document, expected_width=width_padded, expected_depth=depth_padded, expected_height=height, )

	return {
		"layout": layout_document,
		"palette": palette_document,
		"track_rules": track_rules_document,
		"width": width_padded,
		"depth": depth_padded,
		"height": height,
		"original_width": width,
		"original_depth": depth,
		"rail_y": rail_y,
		"track_count": len( track_cells ),
		"track_ys": track_ys,
		"track_lanes": len( { z for x, y, z, name in track_cells } ),
		"used_gauges": used_gauges,
		"block_entity_counts": block_entity_counts,
		"track_block_entity_count": track_block_entity_count,
		"entity_count": len( root[ "entities" ] ) if "entities" in root else 0,
		"noop_counts": noop_counts,
		"normal_state_count": len( normal_states ),
		"air_included": include_air,
		"track_blocks": track_blocks,
		"normal_cells": len( normal_cells ),
		"explicit_air_cells": len( explicit_air_cells ),
	}


def validate_documents(
		*, layout_document: dict[ str, Any ], palette_document: dict[ str, Any ], track_rules_document: dict[ str, Any ], expected_width: int, expected_depth: int, expected_height: int, ) -> None:
	"""Mirror the important codec checks in Java without needing the block registry."""
	palette = palette_document.get( "palette" )
	if not isinstance( palette, dict ) or not palette:
		raise ConversionError( "Generated palette must be a non-empty object" )

	for character, alternatives in palette.items( ):
		if len( character ) != 1 or character.isspace( ):
			raise ConversionError( f"Generated palette key {character!r} is not one non-whitespace character" )
		if not isinstance( alternatives, dict ) or not alternatives:
			raise ConversionError( f"Generated palette entry {character!r} is empty" )
		if any( not isinstance( weight, int ) or weight <= 0 for weight in alternatives.values( ) ):
			raise ConversionError( f"Generated palette entry {character!r} has an invalid weight" )

	if expected_width % CHUNK_SIZE != 0 or expected_depth % CHUNK_SIZE != 0:
		raise ConversionError(
			f"Generated footprint {expected_width}x{expected_depth} is not chunk aligned"
		)

	layers = layout_document.get( "layers" )
	if not isinstance( layers, list ) or len( layers ) != expected_height:
		raise ConversionError( "Generated layout has the wrong height" )
	for y, layer in enumerate( layers ):
		if not isinstance( layer, list ) or len( layer ) != expected_depth:
			raise ConversionError( f"Generated layout layer {y} has the wrong depth" )
		for z, row in enumerate( layer ):
			if not isinstance( row, str ) or len( row ) != expected_width:
				raise ConversionError( f"Generated layout row {z} in layer {y} has the wrong width" )
			for x, character in enumerate( row ):
				if character != " " and character not in palette:
					raise ConversionError(
						f"Generated layout uses unknown character {character!r} at {(x, y, z)}"
					)

	rows = track_rules_document.get( "rows" )
	gauges = track_rules_document.get( "gauges" )
	rail_y = track_rules_document.get( "rail_y" )
	if not isinstance( rows, list ) or len( rows ) != expected_depth:
		raise ConversionError( "Generated track rules have the wrong depth" )
	if not isinstance( gauges, dict ) or not gauges:
		raise ConversionError( "Generated track rules have no gauge palette" )
	if not isinstance( rail_y, int ) or not 0 <= rail_y < expected_height:
		raise ConversionError( f"Generated rail_y {rail_y!r} is outside layout height" )

	has_track = False
	for z, row in enumerate( rows ):
		if not isinstance( row, str ) or len( row ) != expected_width:
			raise ConversionError( f"Generated track rule row {z} has the wrong width" )
		for x, character in enumerate( row ):
			if character == " ":
				continue
			if character not in gauges:
				raise ConversionError(
					f"Generated track rules use unknown gauge character {character!r} at {(x, z)}"
				)
			has_track = True
	if not has_track:
		raise ConversionError( "Generated track rules contain no track cells" )


def write_json( path: Path, document: dict[ str, Any ] ) -> None:
	path.parent.mkdir( parents=True, exist_ok=True )
	with path.open( "w", encoding="utf-8", newline="\n" ) as file:
		json.dump( document, file, indent=2, ensure_ascii=False )
		file.write( "\n" )


def parse_arguments( argv: list[ str ] | None ) -> argparse.Namespace:
	parser = argparse.ArgumentParser(
		description="Convert a Minecraft structure NBT into station layout, palette and track-rule JSON.", formatter_class=argparse.RawDescriptionHelpFormatter,
		epilog=("Cells that originally contained no block are emitted as air by default. "
		        "Cells that originally contained an ignored marker block (barrier/structure_void) "
		        "are emitted as no-op spaces by default.\n"
		        "Padding cells outside the original NBT bounds are always no-op spaces."), )
	parser.add_argument( "nbt", type=Path, help="Input structure NBT file" )
	parser.add_argument(
		"-o", "--output-dir", type=Path, help="Output directory (default: <nbt directory>/generated)", )
	parser.add_argument(
		"--namespace", default=DEFAULT_NAMESPACE, help=f"Resource namespace for generated references (default: {DEFAULT_NAMESPACE})", )
	parser.add_argument(
		"--id", help="Station id / resource path. Default: filename with _<x>_<y>_<z> removed", )
	parser.add_argument(
		"--empty-mode", choices=("air", "blank"), default="air", help="How cells inside the original NBT bounds with no block are represented (default: air)", )
	parser.add_argument(
		"--noop-mode", choices=("blank", "air"), default="blank", help="How ignored marker blocks are represented (default: blank)", )
	parser.add_argument(
		"--noop-block", action="append", default=None, metavar="BLOCK", help=("Block name treated as a no-op marker; may be repeated. "
		                                                                      "Defaults to minecraft:barrier and minecraft:structure_void"), )
	parser.add_argument(
		"--track-block", action="append", default=None, metavar="BLOCK[=GAUGE]", help=("Track block name and its gauge (wide/standard/narrow); may be repeated. "
		                                                                               "Default: create:track=standard"), )
	return parser.parse_args( argv )


def main( argv: list[ str ] | None = None ) -> int:
	arguments = parse_arguments( argv )

	nbt_path: Path = arguments.nbt
	try:
		root = load_structure( nbt_path )
		size = structure_size( root )
		station_id = arguments.id or default_station_id( nbt_path, size )
		validate_resource_id( arguments.namespace, station_id )

		noop_blocks = set(
			arguments.noop_block if arguments.noop_block is not None else DEFAULT_NOOP_BLOCKS
		)
		track_blocks = parse_track_blocks(
			arguments.track_block if arguments.track_block is not None else DEFAULT_TRACK_BLOCKS
		)

		result = convert_structure(
			root, namespace=arguments.namespace, station_id=station_id, empty_mode=arguments.empty_mode, noop_blocks=noop_blocks, noop_mode=arguments.noop_mode, track_blocks=track_blocks, )
	except ConversionError as exception:
		print( f"error: {exception}", file=sys.stderr )
		return 2

	output_dir = (arguments.output_dir if arguments.output_dir is not None else nbt_path.resolve( ).parent / "generated")
	layout_path = output_dir / f"{station_id}.json"
	palette_path = output_dir / station_id / "palette.json"
	track_rules_path = output_dir / station_id / "track_rules.json"

	write_json( layout_path, result[ "layout" ] )
	write_json( palette_path, result[ "palette" ] )
	write_json( track_rules_path, result[ "track_rules" ] )

	layout_id = f"{arguments.namespace}:{station_id}"
	palette_id = f"{arguments.namespace}:{station_id}/palette"
	track_rules_id = f"{arguments.namespace}:{station_id}/track_rules"

	print( f"Loaded {nbt_path}" )
	print(
		f"Original size: {result[ 'original_width' ]} x {result[ 'height' ]} x "
		f"{result[ 'original_depth' ]} (x/y/z)"
	)
	print(
		f"Station footprint: {result[ 'width' ]} x {result[ 'depth' ]} "
		f"(padded {result[ 'width' ] - result[ 'original_width' ]} in X, "
		f"{result[ 'depth' ] - result[ 'original_depth' ]} in Z)"
	)
	print(
		f"Tracks: {result[ 'track_count' ]} blocks, rail_y={result[ 'rail_y' ]}, "
		f"{result[ 'track_lanes' ]} distinct Z lines, gauges="
		f"{', '.join( result[ 'used_gauges' ] )}"
	)
	print(
		f"Layout: {result[ 'normal_state_count' ]} block states, "
		f"{result[ 'normal_cells' ]} non-air cells" + (", air included" if result[ "air_included" ] else ", air not included")
	)
	if result[ "noop_counts" ]:
		dropped = ", ".join(
			f"{name}={count}" for name, count in sorted( result[ "noop_counts" ].items( ) )
		)
		print( f"Ignored marker blocks: {dropped} (mode: {arguments.noop_mode})" )
	if result[ "block_entity_counts" ]:
		print(
			"Warning: block-entity NBT is not representable by the station JSON format. "
			"These block states were kept, but their NBT was ignored:"
		)
		for name, count in sorted( result[ "block_entity_counts" ].items( ) ):
			print( f"  {name}: {count}" )
	if result[ "track_block_entity_count" ]:
		print(
			f"Warning: {result[ 'track_block_entity_count' ]} track blocks had block-entity "
			"data (curves/connections); only their positions and gauges were kept."
		)
	if result[ "entity_count" ]:
		print( f"Warning: ignored {result[ 'entity_count' ]} non-block entities." )

	print( )
	print( f"Wrote layout      {layout_path}  ({layout_id})" )
	print( f"Wrote palette     {palette_path}  ({palette_id})" )
	print( f"Wrote track rules {track_rules_path}  ({track_rules_id})" )
	print( "Validation passed." )
	return 0


if __name__ == "__main__":
	raise SystemExit( main( ) )
