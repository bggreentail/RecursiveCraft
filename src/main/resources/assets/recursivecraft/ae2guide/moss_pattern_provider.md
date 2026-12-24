---
navigation:
  title: Moss Pattern Provider
  icon: recursivecraft:manual_pattern_provider
  position: 323
categories:
- machines
item_ids:
- recursivecraft:manual_pattern_provider
---

# Moss Pattern Provider

<BlockImage id="recursivecraft:manual_pattern_provider" scale="8" />

Connect this provider to a powered ME network with an available channel. It registers its
patterns for 应用能源：共生网络 planning and sends ingredients to an adjacent machine or buffer.
Returned products must enter the provider before the crafting step finishes.

## Patterns and ingredients

Encode inputs and outputs in an AE2 processing pattern and place it in one of the 36 pattern
slots. The provider converts it into a Moss Pattern. Shift-right-click a Moss Pattern in hand
to restore an editable AE2 processing pattern. 应用能源：共生网络 plans the recipe; AE2 does not
execute this pattern a second time.

Moss Patterns try the explicitly configured equivalent inputs even if the original pattern
had substitution disabled. The built-in sand group includes regular and red sand. Packs can
add equivalent groups through `recursivecraft:manual_pattern_substitutes/*` item tags.

## Supply and returns

The provider checks all six adjacent sides in round-robin order. A machine or buffer must
accept every required ingredient. The chosen side remains fixed for partial retries.
Blocking mode pauses a dispatch while the destination still holds matching inputs.

The return inventory shows products received from external automation. Every declared output,
including byproducts, must return before the step is complete. After cancelling an order,
stop the external machine and return its old products before using the recovery button.

The recovery button also returns idle cached items and fluids to ME storage, retaining anything
the network cannot accept. Pending order cleanup blocks recovery. Patterns, Capacity Cards and
blocking mode stay locked during processing or retained returns. Shift-click moves ordinary
items between inventory and hotbar; patterns and cards go to their corresponding machine slots.

The three upgrade slots accept AE2 Capacity Cards. Each card increases the maximum number of
operations in one supply batch by four, starting at 16. The Logic Matrix continues to govern
应用能源：共生网络's execution and recovery speeds.

The header displays the current batch limit. Hover a card or empty upgrade slot for the current
and next limits. These count recipe operations, not pattern slots. Small orders, limited inputs
or slow destinations may use less than the limit; cards do not speed up the external machine.
