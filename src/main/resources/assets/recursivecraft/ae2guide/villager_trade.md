---
navigation:
  title: ME Trader
  icon: recursivecraft:villager_trade_station
  position: 330
categories:
- machines
item_ids:
- recursivecraft:villager_trade_station
---

# ME Trader

<BlockImage id="recursivecraft:villager_trade_station" scale="8" />

It turns villagers into a resource of your ME network: villagers stored in the network
(this mod's **Portable Merchant**, and villager items from Easy Villagers if present) are
indexed into a trade table by the machine, priced against the **station owner's** reputation
and hero level, paid for with items from the network, and the results go straight back in.

## Using it

1. Connect the machine to your ME network (it needs a channel) and store villagers in the network
2. Open the UI: the left column is **products**, the right column is **villager quotes**
3. Click a product on the left - the right column lists **every villager selling it**, cheapest first
4. Click a villager on the right - the left column switches to **everything that villager sells**
5. Pick an amount (1..256) and press **Trade**

The search box matches both **products** and **villager name / profession**, with pinyin
and initials support.

## Reading the UI

**Price** If the current price has a struck-through original price in front of it, that quote is
discounted (reputation / hero of the village / demand). A lower price is shown in blue, a higher
one in red; the discount breakdown lives in the hover tooltip of the payment item.

**Stock** Payment and output both go through the AE network, so the ledger on the trade card
shows "needed / stock": if you are short it turns red and trading stops with `missing_payment`.

**Bulk trades** Up to 256 at once; a failure part-way **rolls back** and the result line tells you
how many completed and why it stopped (network full, stock changed, quote changed, ...).

**Footer** Shows the index revision; with more than 256 villagers only the first 256 are indexed
and the footer says so in red.

## Also worth knowing

The trades double as AE **auto-crafting patterns**: you can order villager trades through your
crafting CPUs. Press **Refresh recipes** to rescan the villagers and update those patterns.

<RecipeFor id="recursivecraft:villager_trade_station" />
