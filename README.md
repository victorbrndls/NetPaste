# NetPaste

A Minecraft mod that adds a multiblock copy/paste tool linked directly to your **Applied Energistics 2 (AE2)** or **Refined Storage (RS)** network—automatically pulling blocks from storage, queueing autocrafting jobs for what's missing, and placing the structure in-world for you.

## Features

- **Multiblock Copy & Paste:** Select two corners to copy structures up to `64×64×64` (max `32,768` blocks) with a `20`-block raycast reach.
- **Saved Schematics:** Store copied structures on physical **Schematic** items (crafted with Paper + Lapis Lazuli, renameable in an Anvil) for offhand direct-pasting, inventory loading/duplicating, and sharing.
- **Ghost Hologram Preview & Rotation:** Preview placement with a translucent hologram (cyan when valid, red for blocked positions), rotated in `90°` horizontal steps and placed flush and centered on the clicked block face.
- **Storage Network Linking:** Bind the **NetPaste Tool** to an **Applied Energistics 2** network (Controller, Wireless Access Point, or AE2's Wireless Access Point link slot) or a **Refined Storage** network (Controller or Wireless Transmitter).
- **Survival Material Extraction:** Pulls required blocks from the linked network first, falling back to your player inventory, with transactional rollback and refunds if extraction or placement fails.
- **Autocrafting Job Queueing:** Automatically checks and queues autocrafting jobs for missing materials on both AE2 and Refined Storage—including an overflow queue that submits remaining AE2 jobs as Crafting CPUs free up, cancellable via `/netpaste cancel`.
- **Creative NetPaste Tool:** A creative-only variant (no crafting recipe) that copies, previews, rotates, and pastes structures freely without requiring an AE2/Refined Storage link or inventory materials.

## Controls & Usage

- **`Shift + Right-click` Controller / Wireless Access Point / Wireless Transmitter:** Link the tool to an AE2 or Refined Storage network.
  > **Note:** Wireless access still requires an active AE2 Wireless Access Point or RS Wireless Transmitter within range (and in the same dimension) even when linked directly to a Controller.
- **`Right-click` (1st & 2nd block):** Set selection corners and copy the structure.
- **`R` / `Shift + R` / `Shift + Mouse Scroll`:** Rotate the paste preview clockwise or counter-clockwise in `90°` steps.
- **`Right-click` target block face:** Paste the copied structure (or queue autocrafting in Survival when linked and materials are missing).
- **`Shift + Right-click` any other block or air:** Clear the current selection or copied structure and cancel pending NetPaste autocraft queue entries (preserves the linked network).
- **Schematics (Offhand & Inventory):**
  - Hold a copied **NetPaste Tool** with an **Empty Schematic** in the opposite hand and **`Right-click`** to move the structure into the schematic.
  - Hold a **Schematic** in the opposite hand alongside a linked **NetPaste Tool** to preview, rotate, and direct-paste it without overwriting the tool's clipboard.
  - **`Right-click` in inventory** (bundle-style) between Tool ↔ Empty Schematic to save a copy, Tool ↔ Filled Schematic to load into the tool, or Filled ↔ Empty Schematic to duplicate.
  - Hold a filled **Schematic** alone and **`Shift + Right-click`** to clear it back to an empty schematic (custom Anvil names are preserved).
- **`/netpaste cancel`:** Cancel pending NetPaste autocraft queue entries (active network jobs already started continue running).

## Target Platform

- **Minecraft:** 26.1.2
- **Mod Loader:** NeoForge
- **Java:** 25

## Integrations

- **Applied Energistics 2** *(optional / supported)*
- **Refined Storage** *(optional / supported)*

## Notes & Known Limitations

- **Block states only:** Copies `BlockState` data only; `BlockEntity` NBT/configurations and AE2 multiparts/cables are not copied.
