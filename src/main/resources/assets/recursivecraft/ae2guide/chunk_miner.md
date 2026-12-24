---
navigation:
  title: ME Chunk Miner
  icon: recursivecraft:chunk_miner
  position: 330
categories:
- machines
item_ids:
- recursivecraft:chunk_miner
---

# ME Chunk Miner

<BlockImage id="recursivecraft:chunk_miner" scale="8" />

The Chunk Miner scans a rectangle of chunks from the top down, one column at a time, and
pushes everything it breaks straight into the linked ME network. Only a linked network and
power are needed - it does not need to be fed items.

## Linking to the network

Right-click the Chunk Miner with a **Network Linker** to bind it to your current ME network,
right-click again to unbind. The state is shown in the title bar:

- Green dot **AE online**: drops are exported into the network as they come in
- Red dot **Unbound**: the machine does nothing until it is linked

See [Energy](ae2:ae2-mechanics/energy.md) for FE vs AE power.

## Reading the UI

**Chunk range (left)** A 9x9 grid of chunks, the machine's own chunk in the middle. Click one
corner, then the opposite corner; the selected rectangle is outlined and its two corners are
marked. A small dark square marks the machine itself.

**Height Y** The lowest and highest Y the machine may mine. Four steppers per value:
-10 / -1 / +1 / +10.

**Operation monitor** Column progress and the current world position, then the energy rows:

- **FE** - the machine's own FE buffer (it fills from cables, and is used first)
- **AE** - how full the linked network's AE buffer is (used when FE runs out)
- **Supply** - the last power mix that was drawn (external FE, AE network, or hybrid)

The last two rows count mined blocks, blocks skipped by the filter, blocks skipped by the
protection tag, and how many items are still waiting in the output cache.

## Block filter

The filter is a **list of marks**, not slots - marking a block never takes the item out of
your inventory. Toggle the button in the card header between **blacklist** (mine everything
except the marks) and **whitelist** (mine only the marks).

There are three ways to mark a block:

<Row>
  <ItemImage id="minecraft:stone" scale="4" />
  <ItemImage id="minecraft:diamond_ore" scale="4" />
  <ItemImage id="minecraft:deepslate" scale="4" />
</Row>

- **Pick it up, then click the filter box** - left-click a block in your inventory the normal
  way to pick it up, then click the filter box. The block is marked and the item goes back to
  your inventory untouched (the same idea as JEI ghost slots); right click and shift click
  still work exactly like vanilla
- **Drag it in from JEI** - drop it anywhere on the filter box
- **Search for it** - typing in the search box hides the box and shows the matching blocks
  instead; click a row to add it, and clear the search box to get the box back

The box grows to fit what you marked (an empty box is just the outline). Left-click a marked
block inside the box to unmark it. More than 27 marks scrolls - use the mouse wheel to move
one row at a time. Up to 64 blocks can be marked. Filtering uses exact blocks: a deepslate
diamond ore is not a diamond ore.

## Upgrades (right tab)

Two slots, and the same card may be stacked in one slot:

- **Speed card** - mines faster, and also raises how many output groups are flushed per tick
- **Fortune card** - applies Fortune to the drops
- **Silk touch card** - drops the block itself (cannot be combined with Fortune)
- **Energy efficiency card** - lowers the FE cost per block

## Pending output

Everything that was mined but not yet accepted by the network waits in the internal cache.
The card shows the first groups in order; the header counts how many groups are waiting. If
the network goes offline or its storage fills up, the machine pauses and the cache keeps
growing until it is full - nothing is ever voided.

**Click a cell to take that group out** - it goes into your inventory, or drops next to the
machine if your inventory is full. The **auto flush** switch in the card header stops the
machine from exporting altogether, so everything piles up in the cache until you turn it back
on (the machine stops once the cache is full).

## Controls

- Title bar button: **Start / Pause**, does not change the binding
- **Bounds** - show or hide the range outline drawn in the world
- **Ghost** - show or hide the block hologram above the machine
- **Reset** - restart the sweep from the first column
- Left tab gear: settings; left tab question mark: this page

## Tips

The filter is checked *before* a block is broken, so a whitelist of a few ores turns the
machine into a slow, cheap ore quarry that leaves the stone alone.

<RecipeFor id="recursivecraft:chunk_miner" />
