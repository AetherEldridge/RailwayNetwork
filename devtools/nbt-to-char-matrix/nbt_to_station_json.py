#!/usr/bin/env python3
"""
Convert a Minecraft structure NBT file into a chunk-puzzle station template.

The station is split into 16x16 chunk parts, mirroring the LostCities
multi-building approach: the station layout references a grid of parts and
each part contains only its own blocks, including its track blocks. The generated files
mirror the subtree below ``data/<namespace>/railwaynetwork/``:

    stations/<station_id>.json
    palettes/<station_id>/palette.json
    track_rules/<station_id>/track_rules.json
    station_parts/<station_id>/<chunkX>_<chunkZ>.json

The corresponding resource ids are:

    <namespace>:<station_id>                              (layout)
    <namespace>:<station_id>/palette                      (palette)
    <namespace>:<station_id>/track_rules                  (track rules)
    <namespace>:<station_id>/<chunkX>_<chunkZ>            (chunk part)

The station is split from its minimum coordinate corner. If the structure's X
or Z size is not a multiple of 16, the incomplete edge chunk is completed with
``minecraft:structure_void`` cells by default. Use ``--padding-block`` to choose
``minecraft:barrier`` instead. These cells are ordinary palette entries in the
generated JSON; the placement layer treats that block state as a reserved cell.
If both X and Z already are multiples of 16, no padding is added.

Track blocks stay in the part layers and are placed together with the rest of
the station. The station track rules are an outside-facing interface: they list
only the track cells that touch the +X, -X, +Z or -Z edge of the original
structure bounding box, grouped by gauge. Every endpoint stores its
station-local position, the track block's ``shape`` property and a
``straightness`` weight, which is currently always ``0``. The converter is
intentionally deterministic: palette characters are assigned in sorted
block-state order.

Block-entity NBT is written to each part's optional ``nbts`` object. Its keys
are part-local positions in ``x,y,z`` form (relative to the chunk part's
minimum corner) and its values are SNBT strings. This mirrors the
``StationPart`` format, where the game parses each value into a
``CompoundTag``. SNBT is used because a JSON object cannot preserve every NBT
numeric and array tag type.

Example:
    python nbt_to_station_json.py station_1_256_28_87.nbt --id station_1

The output files are written below ``<nbt-dir>/generated`` by default. Copy
that directory's contents into ``data/<namespace>/railwaynetwork/`` to install
them. For the bundled namespace that is
``src/main/resources/data/railwaynetwork/railwaynetwork/``.

Non-block entities are reported and otherwise ignored.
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
DEFAULT_PADDING_BLOCK = "minecraft:structure_void"

GAUGE_NAMES = ("wide", "standard", "narrow", "monorail")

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
		if gauge not in GAUGE_NAMES:
			raise ConversionError(
				f"Unknown gauge {gauge!r} for {block_name!r}; "
				f"expected one of {', '.join( GAUGE_NAMES )}"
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


def validate_padding_block( padding_block: str, track_blocks: dict[ str, str ] ) -> str:
	padding_block = padding_block.strip( )
	if not padding_block:
		raise ConversionError( "--padding-block must not be empty" )
	if padding_block in track_blocks:
		raise ConversionError(
			f"Padding block {padding_block!r} cannot also be a track block"
		)
	return padding_block


def convert_structure(
		root: Any, *, namespace: str, station_id: str, empty_mode: str, noop_blocks: set[ str ], noop_mode: str, track_blocks: dict[ str, str ], padding_block: str, ) -> dict[ str, Any ]:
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
	chunk_count_x = width_padded // CHUNK_SIZE
	chunk_count_z = depth_padded // CHUNK_SIZE
	padding_used = width_padded != width or depth_padded != depth

	normal_cells: list[ tuple[ int, int, int, str ] ] = [ ]
	explicit_air_cells: list[ tuple[ int, int, int ] ] = [ ]
	noop_cells: list[ tuple[ int, int, int ] ] = [ ]
	track_cells: list[ tuple[ int, int, int, str, str ] ] = [ ]
	normal_states: set[ str ] = set( )
	noop_counts: Counter[ str ] = Counter( )
	block_entity_counts: Counter[ str ] = Counter( )
	track_block_entity_count = 0
	nbt_cells: list[ tuple[ int, int, int, str ] ] = [ ]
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
		properties = palette_entries[ state_index ].get( "Properties" )
		has_nbt = "nbt" in block
		if has_nbt:
			block_entity_counts[ block_name ] += 1
			nbt_tag = block[ "nbt" ]
			if not isinstance( nbt_tag, nbtlib.Compound ):
				raise ConversionError(
					f"Block at {position} has a non-compound NBT tag: {type( nbt_tag ).__name__}"
				)
			nbt_cells.append( (x, y, z, nbtlib.serialize_tag( nbt_tag, compact=True )) )

		if block_name in track_blocks:
			shape = None if properties is None else properties.get( "shape" )
			if shape is None or not str( shape ).strip( ):
				raise ConversionError(
					f"Track block {block_name!r} at {position} has no 'shape' property, "
					"which the station track rules need for an endpoint"
				)
			track_cells.append( (x, y, z, block_name, str( shape )) )
			if has_nbt:
				track_block_entity_count += 1
		
		if block_name in noop_blocks:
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
			"at least one connectable track endpoint."
		)
	
	# Only track cells on the original NBT bounding box can be reached from
	# outside the station. Interior tracks stay in the part layers.
	interface_cells = [
		cell for cell in track_cells
		if cell[ 0 ] in (0, width - 1) or cell[ 2 ] in (0, depth - 1)
	]
	if not interface_cells:
		raise ConversionError(
			"No track blocks touch the +X, -X, +Z or -Z edge of the structure "
			"bounding box. The station track rules format requires at least one "
			"connectable track endpoint."
		)
	
	used_gauges = sorted( { track_blocks[ cell[ 3 ] ] for cell in track_cells } )

	padding_is_air = padding_used and padding_block in AIR_BLOCK_NAMES
	include_air = empty_mode == "air" or noop_mode == "air" or bool( explicit_air_cells ) or padding_is_air
	state_order = sorted( normal_states )
	character_iterator = iter_characters( )
	state_to_char: dict[ str, str ] = { }
	char_to_state: dict[ str, str ] = { }

	if include_air:
		char_to_state[ AIR_CHAR ] = "minecraft:air"

	def next_character( ) -> str:
		try:
			return next( character_iterator )
		except StopIteration as exception:
			raise ConversionError(
				"The structure contains too many distinct block states for the "
				"single-character station palette."
			) from exception

	for state in state_order:
		character = next_character( )
		state_to_char[ state ] = character
		char_to_state[ character ] = state

	padding_char: str | None = None
	if padding_used:
		if padding_block in AIR_BLOCK_NAMES:
			padding_char = AIR_CHAR
		else:
			if padding_block not in state_to_char:
				character = next_character( )
				state_to_char[ padding_block ] = character
				char_to_state[ character ] = padding_block
			padding_char = state_to_char[ padding_block ]

	# Build the full chunk-aligned layout grid. Cells inside the original NBT
	# bounds follow --empty-mode; cells outside them are padding and must be
	# filled with the reserved padding block.
	fill_character = AIR_CHAR if empty_mode == "air" else " "
	grid: list[ list[ list[ str ] ] ] = [ ]
	for _y in range( height ):
		layer: list[ list[ str ] ] = [ ]
		for z in range( depth_padded ):
			if z < depth:
				row = [ fill_character ] * width + [ padding_char or " " ] * (width_padded - width)
			else:
				row = [ padding_char or " " ] * width_padded
			layer.append( row )
		grid.append( layer )

	for x, y, z in noop_cells:
		grid[ y ][ z ][ x ] = AIR_CHAR if noop_mode == "air" else " "
	for x, y, z in explicit_air_cells:
		grid[ y ][ z ][ x ] = AIR_CHAR
	for x, y, z, state in normal_cells:
		grid[ y ][ z ][ x ] = state_to_char[ state ]

	nbt_entries_by_part: dict[ tuple[ int, int ], list[ tuple[ int, int, int, str ] ] ] = { }
	for x, y, z, snbt in nbt_cells:
		part_key = (x // CHUNK_SIZE, z // CHUNK_SIZE)
		nbt_entries_by_part.setdefault( part_key, [ ] ).append( (x % CHUNK_SIZE, y, z % CHUNK_SIZE, snbt) )

	part_documents: dict[ tuple[ int, int ], dict[ str, Any ] ] = { }
	for chunk_x in range( chunk_count_x ):
		for chunk_z in range( chunk_count_z ):
			layers: list[ list[ str ] ] = [ ]
			for y in range( height ):
				rows: list[ str ] = [ ]
				for local_z in range( CHUNK_SIZE ):
					global_z = chunk_z * CHUNK_SIZE + local_z
					rows.append( "".join( grid[ y ][ global_z ][ chunk_x * CHUNK_SIZE: (chunk_x + 1) * CHUNK_SIZE ] ) )
				layers.append( rows )
			part_document: dict[ str, Any ] = { "layers": layers }
			nbt_entries = nbt_entries_by_part.get( (chunk_x, chunk_z) )
			if nbt_entries is not None:
				part_document[ "nbts" ] = {
					f"{local_x},{local_y},{local_z}": snbt
					for local_x, local_y, local_z, snbt in sorted( nbt_entries )
				}
			part_documents[ (chunk_x, chunk_z) ] = part_document

	palette_document = {
		"palette": { character: { state: 1 } for character, state in char_to_state.items( ) }
	}
	layout_document = {
		"palette": f"{namespace}:{station_id}/palette",
		"track_rules": f"{namespace}:{station_id}/track_rules",
		"dimx": chunk_count_x,
		"dimz": chunk_count_z,
		"height": height,
		"parts": [ [ f"{namespace}:{station_id}/{chunk_x}_{chunk_z}" for chunk_z in range( chunk_count_z ) ] for chunk_x in range( chunk_count_x ) ],
	}
	interface_by_gauge: dict[ str, list[ dict[ str, Any ] ] ] = { }
	for x, y, z, name, shape in interface_cells:
		gauge = track_blocks[ name ]
		interface_by_gauge.setdefault( gauge, [ ] ).append( { "pos": [ x, y, z ], "shape": shape, "straightness": 0 } )
	track_rules_document = {
		gauge: sorted( entries, key=lambda entry: tuple( entry[ "pos" ] ) )
		for gauge, entries in sorted( interface_by_gauge.items( ) )
	}

	padding_cells = height * (width_padded * depth_padded - width * depth)
	validate_documents(
		layout_document=layout_document, palette_document=palette_document, track_rules_document=track_rules_document, part_documents=part_documents, expected_dimx=chunk_count_x, expected_dimz=chunk_count_z,
		expected_height=height, expected_width=width_padded, expected_depth=depth_padded, )

	return {
		"layout": layout_document,
		"palette": palette_document,
		"track_rules": track_rules_document,
		"parts": part_documents,
		"chunk_x": chunk_count_x,
		"chunk_z": chunk_count_z,
		"part_count": len( part_documents ),
		"width": width_padded,
		"depth": depth_padded,
		"height": height,
		"original_width": width,
		"original_depth": depth,
		"padding_x": width_padded - width,
		"padding_z": depth_padded - depth,
		"padding_cells": padding_cells,
		"padding_block": padding_block if padding_used else None,
		"track_count": len( track_cells ),
		"interface_count": len( interface_cells ),
		"used_gauges": used_gauges,
		"interface_gauges": sorted( interface_by_gauge ),
		"block_entity_counts": block_entity_counts,
		"track_block_entity_count": track_block_entity_count,
		"nbt_cell_count": len( nbt_cells ),
		"nbt_part_count": len( nbt_entries_by_part ),
		"entity_count": len( root[ "entities" ] ) if "entities" in root else 0,
		"noop_counts": noop_counts,
		"normal_state_count": len( normal_states ),
		"air_included": include_air,
		"track_blocks": track_blocks,
		"normal_cells": len( normal_cells ),
		"explicit_air_cells": len( explicit_air_cells ),
	}


def validate_documents(
		*, layout_document: dict[ str, Any ], palette_document: dict[ str, Any ], track_rules_document: dict[ str, Any ], part_documents: dict[ tuple[ int, int ], dict[ str, Any ] ], expected_dimx: int,
		expected_dimz: int, expected_height: int, expected_width: int, expected_depth: int, ) -> None:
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

	if not isinstance( track_rules_document, dict ) or not track_rules_document:
		raise ConversionError( "Generated track rules must define at least one connectable track endpoint" )
	
	interface_positions: set[ tuple[ int, int, int ] ] = set( )
	for gauge, entries in track_rules_document.items( ):
		if gauge not in GAUGE_NAMES:
			raise ConversionError( f"Generated track rules use unknown gauge {gauge!r}" )
		if not isinstance( entries, list ) or not entries:
			raise ConversionError( f"Generated track gauge {gauge!r} has no connectable endpoints" )
		for entry in entries:
			if not isinstance( entry, dict ):
				raise ConversionError( f"Generated track endpoint for gauge {gauge!r} is not an object" )
			pos = entry.get( "pos" )
			if not isinstance( pos, list ) or len( pos ) != 3 or any( not isinstance( value, int ) or isinstance( value, bool ) for value in pos ):
				raise ConversionError( f"Generated track endpoint for gauge {gauge!r} has an invalid pos {pos!r}" )
			x, y, z = pos
			if not (0 <= x < expected_width and 0 <= y < expected_height and 0 <= z < expected_depth):
				raise ConversionError( f"Generated track endpoint {pos!r} is outside the station footprint" )
			position = (x, y, z)
			if position in interface_positions:
				raise ConversionError( f"Generated track endpoint {pos!r} is listed more than once" )
			interface_positions.add( position )
			shape = entry.get( "shape" )
			if not isinstance( shape, str ) or not shape.strip( ):
				raise ConversionError( f"Generated track endpoint {pos!r} has an invalid shape {shape!r}" )
			straightness = entry.get( "straightness" )
			if not isinstance( straightness, int ) or isinstance( straightness, bool ) or straightness < 0:
				raise ConversionError( f"Generated track endpoint {pos!r} has an invalid straightness {straightness!r}" )

	if expected_width % CHUNK_SIZE != 0 or expected_depth % CHUNK_SIZE != 0:
		raise ConversionError(
			f"Generated footprint {expected_width}x{expected_depth} is not chunk aligned"
		)

	if layout_document.get( "dimx" ) != expected_dimx or layout_document.get( "dimz" ) != expected_dimz:
		raise ConversionError( "Generated layout has the wrong chunk dimensions" )
	if layout_document.get( "height" ) != expected_height:
		raise ConversionError( "Generated layout has the wrong height" )

	parts_grid = layout_document.get( "parts" )
	if not isinstance( parts_grid, list ) or len( parts_grid ) != expected_dimx:
		raise ConversionError( "Generated layout has the wrong part grid" )

	for chunk_x, column in enumerate( parts_grid ):
		if not isinstance( column, list ) or len( column ) != expected_dimz:
			raise ConversionError( f"Generated layout part column {chunk_x} has the wrong size" )
		for chunk_z, part_id in enumerate( column ):
			if not isinstance( part_id, str ):
				raise ConversionError( f"Generated layout part at {(chunk_x, chunk_z)} is not a string" )
			part_document = part_documents.get( (chunk_x, chunk_z) )
			if part_document is None:
				raise ConversionError( f"Generated layout references missing part {part_id!r}" )

			layers = part_document.get( "layers" )
			if not isinstance( layers, list ) or len( layers ) != expected_height:
				raise ConversionError( f"Generated part {part_id!r} has the wrong height" )
			for y, layer in enumerate( layers ):
				if not isinstance( layer, list ) or len( layer ) != CHUNK_SIZE:
					raise ConversionError( f"Generated part {part_id!r} layer {y} has the wrong depth" )
				for z, row in enumerate( layer ):
					if not isinstance( row, str ) or len( row ) != CHUNK_SIZE:
						raise ConversionError( f"Generated part {part_id!r} row {z} in layer {y} has the wrong width" )
					for x, character in enumerate( row ):
						if character != " " and character not in palette:
							raise ConversionError(
								f"Generated part {part_id!r} uses unknown character {character!r} at {(x, y, z)}"
							)

			nbts = part_document.get( "nbts" )
			if nbts is not None:
				if not isinstance( nbts, dict ):
					raise ConversionError( f"Generated part {part_id!r} has a non-object nbts field" )
				for key, snbt in nbts.items():
					if not isinstance( key, str ) or not isinstance( snbt, str ):
						raise ConversionError( f"Generated part {part_id!r} has a non-string NBT entry" )
					parts = key.split( "," )
					if len( parts ) != 3:
						raise ConversionError( f"Generated part {part_id!r} has an invalid NBT position key {key!r}" )
					try:
						nbt_x, nbt_y, nbt_z = (int( part.strip( ) ) for part in parts)
					except ValueError as exception:
						raise ConversionError(
							f"Generated part {part_id!r} has an invalid NBT position key {key!r}"
						) from exception
					if not (0 <= nbt_x < CHUNK_SIZE and 0 <= nbt_y < expected_height and 0 <= nbt_z < CHUNK_SIZE):
						raise ConversionError(
							f"Generated part {part_id!r} has NBT at out-of-bounds position {(nbt_x, nbt_y, nbt_z)}"
						)
					try:
						nbtlib.parse_nbt( snbt )
					except Exception as exception:
						raise ConversionError(
							f"Generated part {part_id!r} has invalid SNBT at {key!r}: {exception}"
						) from exception

	for x, y, z in interface_positions:
		part_document = part_documents.get( (x // CHUNK_SIZE, z // CHUNK_SIZE) )
		if part_document is None:
			raise ConversionError( f"No generated part contains track endpoint {(x, y, z)}" )
		character = part_document[ "layers" ][ y ][ z % CHUNK_SIZE ][ x % CHUNK_SIZE ]
		if character == " ":
			raise ConversionError( f"Generated track endpoint {(x, y, z)} points at an empty layer cell" )


def write_json( path: Path, document: dict[ str, Any ] ) -> None:
	path.parent.mkdir( parents=True, exist_ok=True )
	with path.open( "w", encoding="utf-8", newline="\n" ) as file:
		json.dump( document, file, indent=2, ensure_ascii=False )
		file.write( "\n" )


def parse_arguments( argv: list[ str ] | None ) -> argparse.Namespace:
	parser = argparse.ArgumentParser(
		description="Convert a Minecraft structure NBT into chunk-puzzle station layout, palette, track-rule and part JSON.", formatter_class=argparse.RawDescriptionHelpFormatter,
		epilog=("Cells that originally contained no block are emitted as air by default. "
		        "Cells that originally contained an ignored marker block (barrier/structure_void) "
		        "are emitted as no-op spaces by default.\n"
		        "Cells outside the original NBT bounds, used to complete an incomplete edge chunk, "
		        "are filled with --padding-block (default: minecraft:structure_void)."), )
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
		"--track-block", action="append", default=None, metavar="BLOCK[=GAUGE]", help=("Track block name and its gauge (wide/standard/narrow/monorail); may be repeated. "
		                                                                               "Track blocks stay in the part layers; the list is used to find the "
		                                                                               "connectable endpoints on the NBT bounding box. When given, this "
		                                                                               "list replaces the default; include every track block name. "
		                                                                               "Default: create:track=standard"), )
	parser.add_argument(
		"--padding-block", default=DEFAULT_PADDING_BLOCK, metavar="BLOCK", help=("Block used to fill the unused cells of an incomplete edge chunk. "
		                                                                         f"Default: {DEFAULT_PADDING_BLOCK}; use minecraft:barrier for a visible marker."), )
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
		track_and_noop_overlap = sorted( set( track_blocks ) & noop_blocks )
		if track_and_noop_overlap:
			raise ConversionError(
				f"Blocks cannot be both track and no-op markers: {', '.join( track_and_noop_overlap )}"
			)
		padding_block = validate_padding_block( arguments.padding_block, track_blocks )

		result = convert_structure(
			root, namespace=arguments.namespace, station_id=station_id, empty_mode=arguments.empty_mode, noop_blocks=noop_blocks, noop_mode=arguments.noop_mode, track_blocks=track_blocks,
			padding_block=padding_block, )
	except ConversionError as exception:
		print( f"error: {exception}", file=sys.stderr )
		return 2

	output_dir = (arguments.output_dir if arguments.output_dir is not None else nbt_path.resolve( ).parent / "generated")
	layout_path = output_dir / "stations" / f"{station_id}.json"
	palette_path = output_dir / "palettes" / station_id / "palette.json"
	track_rules_path = output_dir / "track_rules" / station_id / "track_rules.json"
	part_dir = output_dir / "station_parts" / station_id

	write_json( layout_path, result[ "layout" ] )
	write_json( palette_path, result[ "palette" ] )
	write_json( track_rules_path, result[ "track_rules" ] )
	for (chunk_x, chunk_z), part_document in result[ "parts" ].items( ):
		write_json( part_dir / f"{chunk_x}_{chunk_z}.json", part_document )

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
		f"(padded {result[ 'padding_x' ]} in X, {result[ 'padding_z' ]} in Z)"
	)
	print(
		f"Chunk grid: {result[ 'chunk_x' ]} x {result[ 'chunk_z' ]} "
		f"({result[ 'part_count' ]} parts)"
	)
	if result[ "padding_block" ] is not None:
		print(
			f"Chunk padding: {result[ 'padding_cells' ]} cells filled with "
			f"{result[ 'padding_block' ]}"
		)
	print(
		f"Tracks: {result[ 'track_count' ]} blocks, "
		f"{result[ 'interface_count' ]} connectable endpoints; "
		f"interface gauges={', '.join( result[ 'interface_gauges' ] )}; "
		f"all track gauges={', '.join( result[ 'used_gauges' ] )}"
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
			f"Block-entity NBT: exported {result[ 'nbt_cell_count' ]} entries to "
			f"'nbts' in {result[ 'nbt_part_count' ]} parts:"
		)
		for name, count in sorted( result[ "block_entity_counts" ].items( ) ):
			print( f"  {name}: {count}" )
	if result[ "track_block_entity_count" ]:
		print(
			f"Note: {result[ 'track_block_entity_count' ]} track blocks had block-entity "
			"data; it is exported in 'nbts' at their part-local positions."
		)
	if result[ "entity_count" ]:
		print( f"Warning: ignored {result[ 'entity_count' ]} non-block entities." )

	print( )
	print( f"Wrote layout      {layout_path}  ({layout_id})" )
	print( f"Wrote palette     {palette_path}  ({palette_id})" )
	print( f"Wrote track rules {track_rules_path}  ({track_rules_id})" )
	print( f"Wrote parts       {part_dir}  ({result[ 'part_count' ]} files)" )
	print( "Validation passed." )
	return 0


if __name__ == "__main__":
	raise SystemExit( main( ) )
