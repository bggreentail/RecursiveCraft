---
navigation:
  title: ME Auto Farm
  icon: recursivecraft:auto_farm
  position: 320
categories:
- machines
item_ids:
- recursivecraft:auto_farm
---

# ME Auto Farm

<BlockImage id="recursivecraft:auto_farm" scale="8" />

The Auto Farm packs a whole field into one block: 16 beds, one crop each, and the machine
grows and harvests them on its own. Automatic return sends harvested surplus into the linked
ME network by default. You do not need to babysit it - only a linked network, water and power.

## Linking to the network

Right-click the Auto Farm with a **Network Linker** to bind it to your current ME network,
right-click again to unbind. The binding state is shown in the title bar of the UI:

- Green dot **AE online**: the network is available for power, water and enabled exports
- Red dot **Unbound**: the machine does nothing until it is linked

Only the owner or an operator may change the binding. Unlinking stops the machine immediately,
but nothing already cached is lost. See [Energy](ae2:ae2-mechanics/energy.md) for FE vs AE power.

## Reading the UI

The native screen uses three horizontal meters for FE, AE and water. Below them,
pending output grows into slots only when surplus is present. Left-click picks up
a stack, right-click picks up half, and Shift-click moves a full stack to your
inventory if it fits. Scroll inside the output frame to move by one row. The
seed retention minimum stays protected, and its local reserve continues to fill even when automatic return is off.


<Row>
  <ItemImage id="minecraft:wheat_seeds" scale="4" />
  <ItemImage id="minecraft:water_bucket" scale="4" />
  <ItemImage id="recursivecraft:speed_card" scale="4" />
</Row>

**Beds (16 slots)** One crop per slot. The bar at the bottom of a slot is that plant's growth.
The legend next to the grid shows the four states: ready, growing, empty, fault. Hover a red
slot to see why it failed (unrecognised seed, or the wrong substrate).

**Substrate (3 slots)** Whatever the crop needs: dirt, sand, a water bucket, and so on.
Substrate is **not consumed**, and every plant may match any one of the three slots.

**Upgrade slots (bookmark on the right, 2 slots)** 应用能源：共生网络 level 1–4 Speed/Fortune Cards and Energy Efficiency Cards.
Each tiered category accepts one card; Efficiency Cards retain their original stacking:

- Speed Cards shorten the growth cycle
- Energy Efficiency Cards cut the energy per cycle

**FE / AE / internal water tank** Power can come from FE or straight from AE. Water has to be
supplied to the internal tank, or be available in the network. The current value is printed
at the right end of each horizontal meter.

**Output cache** Holds up to 2048 stacks. Automatic return is enabled by default,
including in existing saves. Turn it off to keep producing into the local buffer
and take items manually. A full buffer pauses production without discarding paid
harvests. Turning return back on resumes export; seed minima remain protected.
The setting is saved with the machine and is independent of Start / Pause.

**Cycle / harvests / period** The two readouts at the top right: cycle progress for the
current batch, total batches harvested since it was placed, and how long one batch takes
(after speed upgrades).

## Controls

- Top-right button: **Start / Pause**. It does not touch the binding, it just stops the machine
  from settling new cycles
- **Auto return** at the top right of the output frame: turn automatic ME export on or off
- Gear in the left tab: the seed retention settings and local reserves
- Question mark in the left tab: the page you are reading

## Notes

One crop per slot means 16 slots can hold 16 different crops and each bed settles on its own,
so a "batch" is one full pass over every usable bed - speeding the cycle up with cards is
cheaper in AE channels than placing more machines.

<RecipeFor id="recursivecraft:auto_farm" />


## Seed retention card

Independent seed and sapling drops require a seed retention card. Crops that are also their own main produce keep producing normally; existing planting templates remain reusable. The card does not create missing startup seeds.

Open the farm settings to configure exact item/component rules. Upper cells select a rule, lower cells hold real local reserves. Mark copies the carried item's identity without consuming it. Native pickup, half pickup, dragging and Shift transfers remain available.

Matching planting templates count toward the minimum. New harvests fill the local reserve first and export only surplus to ME. Available counts describe local surplus awaiting export; exported items appear in the ME terminal. Removing the card keeps reserves and settings, while new batches stop generating independent seed drops. Paid batches keep their original policy.
