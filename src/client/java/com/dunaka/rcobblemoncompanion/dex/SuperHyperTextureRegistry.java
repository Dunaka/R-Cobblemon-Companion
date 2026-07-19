package com.dunaka.rcobblemoncompanion.dex;

import com.dunaka.rcobblemoncompanion.client.RCobblemonCompanionClient;
import com.dunaka.rcobblemoncompanion.client.RoanokeDetection;
import net.fabricmc.fabric.api.client.networking.v1.ClientPlayConnectionEvents;
import net.fabricmc.fabric.api.resource.ResourceManagerHelper;
import net.fabricmc.fabric.api.resource.SimpleSynchronousResourceReloadListener;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.server.packs.PackResources;
import net.minecraft.server.packs.PackType;
import net.minecraft.server.packs.metadata.pack.PackMetadataSection;
import net.minecraft.server.packs.resources.ResourceManager;

import java.util.Collections;
import java.util.HashSet;
import java.util.List;
import java.util.Map;
import java.util.Set;
import java.util.regex.Matcher;
import java.util.regex.Pattern;

/**
 * Scans whatever resource packs are currently loaded for Super/Hyper Pokemon textures, instead of
 * relying on a hardcoded species list — so the mod stays correct as Roanoke's staff add/remove
 * skins, with no client update needed.
 *
 * Expected layout (matches Cobblemon's own texture convention, just with an extra suffix), e.g.:
 *   assets/cobblemon/textures/pokemon/0001_bulbasaur/bulbasaur_super.png
 *   assets/cobblemon/textures/pokemon/0001_bulbasaur/bulbasaur_shiny_super.png
 *   assets/cobblemon/textures/pokemon/0001_bulbasaur/bulbasaur_female_shiny_hyper.png
 *
 * Rescans on every resource reload (covers both "pack already cached at launch" and "pack just
 * got (re)downloaded/applied after joining Roanoke"). Restricted to Roanoke, and safe: any missing
 * pack or unexpected layout just results in empty lookups, never a crash.
 *
 * We do NOT read textures via the merged ResourceManager#listResources — that view only exposes
 * the single highest-priority resource per path, which in practice tends to just be whatever the
 * game treats as "the" server resource pack. Some client mods let players keep an older cached
 * Roanoke pack loaded alongside (or instead of) the live one, add it back as a regular local pack,
 * or otherwise result in more than one loaded pack that's "ours". To catch all of those, we instead
 * walk ResourceManager#listPacks() ourselves and read directly from every individual PackResources
 * whose pack.mcmeta "description" contains "roanoke" (case-insensitive, e.g. "Roanoke Resources
 * 1.35.0") — server pack, cached copy, or manually added local pack alike — and ignore every other
 * loaded pack entirely. We match on the mcmeta description rather than packId() since that's the
 * value Roanoke's own pack build actually stamps onto every pack, whereas packId() is often just a
 * filename/source string a client mod is free to mangle. If no loaded pack matches,
 * or a matching pack can't be read for any reason, we simply end up with empty lookups; nothing
 * here can throw during normal Pokedex use.
 *
 * NOTE: this only tracks WHICH species have Super/Hyper textures available, so the mod doesn't
 * offer/apply an aspect with nothing behind it. It does not by itself make Cobblemon render those
 * textures — that still requires resolver JSON entries mapping the "super"/"hyper" aspects to
 * these texture paths (see chat notes). This registry is what those resolvers would need to be
 * generated for, if/when we build that part.
 */
public final class SuperHyperTextureRegistry {

    private static final ResourceLocation RELOAD_ID =
            ResourceLocation.fromNamespaceAndPath("r-cobblemon-companion", "super_hyper_texture_scan");

    // Base name, with an optional trailing "_female" and/or "_shiny" stripped, then a mandatory
    // "_super" or "_hyper" before the extension. Matches all four example files above.
    private static final Pattern FILE_PATTERN =
            Pattern.compile("^(.+?)(?:_female)?(_shiny)?_(super|hyper)\\.png$");

    private static volatile Set<String> speciesWithSuper = Collections.emptySet();
    private static volatile Set<String> speciesWithHyper = Collections.emptySet();

    // Full texture paths, keyed by base species name, separated by shiny/non-shiny so the
    // resolver injector (SuperHyperResolverInjector) can wire up the right variant instead of
    // just knowing "this species has a Super/Hyper texture somewhere".
    private static volatile Map<String, ResourceLocation> superNormalTextures = Collections.emptyMap();
    private static volatile Map<String, ResourceLocation> superShinyTextures = Collections.emptyMap();
    private static volatile Map<String, ResourceLocation> hyperNormalTextures = Collections.emptyMap();
    private static volatile Map<String, ResourceLocation> hyperShinyTextures = Collections.emptyMap();

    private SuperHyperTextureRegistry() {
    }

    public static boolean hasSuper(String speciesId) {
        return speciesId != null
                && com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRServerCapabilitiesEnabled()
                && speciesWithSuper.contains(speciesId);
    }

    public static boolean hasHyper(String speciesId) {
        return speciesId != null
                && com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRServerCapabilitiesEnabled()
                && speciesWithHyper.contains(speciesId);
    }

    /**
     * True if the last scan (gated to Roanoke, run on every resource reload) found ANY Super or
     * Hyper texture at all, regardless of species. False means either we're not on Roanoke, we are
     * but the player doesn't have the Roanoke server resource pack applied, or the "R Server
     * capabilities" config toggle is off — used to decide whether the Super/Hyper Pokedex buttons
     * should say "not available" instead of their normal tooltip.
     */
    public static boolean isLoaded() {
        if (!com.dunaka.rcobblemoncompanion.config.RCompanionClientConfig.isRServerCapabilitiesEnabled()) {
            return false;
        }
        return !speciesWithSuper.isEmpty() || !speciesWithHyper.isEmpty();
    }

    public static ResourceLocation superTexture(String speciesId, boolean shiny) {
        if (speciesId == null) return null;
        return (shiny ? superShinyTextures : superNormalTextures).get(speciesId);
    }

    public static ResourceLocation hyperTexture(String speciesId, boolean shiny) {
        if (speciesId == null) return null;
        return (shiny ? hyperShinyTextures : hyperNormalTextures).get(speciesId);
    }

    public static void init() {
        ResourceManagerHelper.get(PackType.CLIENT_RESOURCES).registerReloadListener(
                new SimpleSynchronousResourceReloadListener() {
                    @Override
                    public ResourceLocation getFabricId() {
                        return RELOAD_ID;
                    }

                    @Override
                    public void onResourceManagerReload(ResourceManager manager) {
                        rescan(manager);
                    }
                }
        );

        // Belt-and-suspenders: also clear immediately on disconnect so a stale list can't linger
        // into a non-Roanoke session between resource reloads.
        ClientPlayConnectionEvents.DISCONNECT.register((handler, client) -> {
            speciesWithSuper = Collections.emptySet();
            speciesWithHyper = Collections.emptySet();
        });

        // Mods like KeepTheResourcePack cache a previously-downloaded server pack and re-apply it
        // via DownloadedPackSource.pushLocalPack() at game boot, well before the player is connected
        // to any server — at that point RoanokeDetection.isOnRoanoke() is still false, so the
        // resource-reload rescan() triggered by that early pack load bails out and clears our data.
        // Then, when the player actually joins Roanoke, KTRP recognizes it already has that exact
        // pack UUID cached and short-circuits the server's re-push (KTRP's MixinServerPackManager
        // reports it as immediately APPLIED) instead of letting a normal download/apply cycle run —
        // so no further resource reload ever fires, and our registry is left permanently empty for
        // the session even though the Roanoke pack is genuinely loaded. Registered AFTER
        // RoanokeDetection.init() (see RCobblemonCompanionClient's init order), so onRoanoke is
        // already up to date by the time this listener runs; forcing a rescan directly off the
        // current resource manager here — independent of whether a reload event actually
        // accompanied the join — covers both the vanilla-download and the KTRP-cached-pack cases.
        ClientPlayConnectionEvents.JOIN.register((handler, sender, client) -> rescanNow());
    }

    /** Re-runs the Roanoke Super/Hyper texture scan against the current resource manager right now,
     *  instead of waiting for a resource-reload event that a caching mod like KeepTheResourcePack may
     *  skip firing. Safe to call whenever — a no-op (empty result) off Roanoke. */
    public static void rescanNow() {
        net.minecraft.client.Minecraft mc = net.minecraft.client.Minecraft.getInstance();
        if (mc != null) {
            rescan(mc.getResourceManager());
        }
    }

    private static String safePackId(PackResources pack) {
        try {
            return pack.packId();
        } catch (Exception e) {
            return "<unknown>";
        }
    }

    /**
     * Matches on the pack.mcmeta "description" field (e.g. "Roanoke Resources 1.35.0") rather than
     * packId(), since the description is what Roanoke's build actually stamps onto every pack we
     * ship — packId() is often just a filename/source string a client mod is free to mangle.
     */
    private static boolean isRoanokePack(PackResources pack) {
        try {
            PackMetadataSection meta = pack.getMetadataSection(PackMetadataSection.TYPE);
            if (meta == null) {
                return false;
            }
            String description = meta.description().getString();
            return description != null && description.toLowerCase(java.util.Locale.ROOT).contains("roanoke");
        } catch (Exception e) {
            // A pack with missing/unreadable metadata just doesn't count as ours.
            return false;
        }
    }

    /**
     * Pulls a dotted version number (e.g. "1.35.0") off the end of a pack.mcmeta description like
     * "Roanoke Resources 1.35.0", for ordering multiple matching Roanoke packs against each other.
     * Returns null if the description doesn't end in something version-shaped — callers must treat
     * that as "lowest priority", not skip/crash: an unversioned Roanoke pack should still merge in,
     * it just shouldn't win a texture over a versioned one.
     */
    private static final Pattern VERSION_PATTERN = Pattern.compile("(\\d+(?:\\.\\d+)+)\\s*$");

    private static int[] extractVersion(String description) {
        if (description == null) {
            return null;
        }
        Matcher m = VERSION_PATTERN.matcher(description.trim());
        if (!m.find()) {
            return null;
        }
        String[] parts = m.group(1).split("\\.");
        int[] version = new int[parts.length];
        for (int i = 0; i < parts.length; i++) {
            try {
                version[i] = Integer.parseInt(parts[i]);
            } catch (NumberFormatException e) {
                // Shouldn't happen given the pattern, but never let a weird number crash the scan.
                return null;
            }
        }
        return version;
    }

    // Unversioned packs (null) always sort as the lowest priority. Versioned packs compare
    // component-by-component (1.35.0 > 1.9.0 > 1.9), with missing trailing components treated as 0.
    private static int compareVersions(int[] a, int[] b) {
        if (a == null && b == null) return 0;
        if (a == null) return -1;
        if (b == null) return 1;
        int len = Math.max(a.length, b.length);
        for (int i = 0; i < len; i++) {
            int av = i < a.length ? a[i] : 0;
            int bv = i < b.length ? b[i] : 0;
            int cmp = Integer.compare(av, bv);
            if (cmp != 0) return cmp;
        }
        return 0;
    }

    private static int[] safeVersion(PackResources pack) {
        try {
            PackMetadataSection meta = pack.getMetadataSection(PackMetadataSection.TYPE);
            String description = meta != null ? meta.description().getString() : null;
            return extractVersion(description);
        } catch (Exception e) {
            // No readable version — treat exactly like "no version found" (lowest priority).
            return null;
        }
    }

    private static void rescan(ResourceManager manager) {
        try {
            if (!RoanokeDetection.isOnRoanoke()) {
                speciesWithSuper = Collections.emptySet();
                speciesWithHyper = Collections.emptySet();
                superNormalTextures = Collections.emptyMap();
                superShinyTextures = Collections.emptyMap();
                hyperNormalTextures = Collections.emptyMap();
                hyperShinyTextures = Collections.emptyMap();
                return;
            }

            Set<String> supers = new HashSet<>();
            Set<String> hypers = new HashSet<>();
            Map<String, ResourceLocation> superNormal = new java.util.HashMap<>();
            Map<String, ResourceLocation> superShiny = new java.util.HashMap<>();
            Map<String, ResourceLocation> hyperNormal = new java.util.HashMap<>();
            Map<String, ResourceLocation> hyperShiny = new java.util.HashMap<>();

            List<PackResources> roanokePacks = manager.listPacks()
                    .filter(SuperHyperTextureRegistry::isRoanokePack)
                    // Ascending order: lowest/unversioned packs are merged in first, then
                    // progressively overwritten by higher-versioned ones, so the highest version
                    // present ends up "winning" any texture that exists in more than one pack.
                    .sorted((a, b) -> compareVersions(safeVersion(a), safeVersion(b)))
                    .toList();

            for (PackResources pack : roanokePacks) {
                try {
                    pack.listResources(PackType.CLIENT_RESOURCES, "cobblemon", "textures/pokemon",
                            (loc, ioSupplier) -> {
                                if (!loc.getPath().endsWith(".png")) {
                                    return;
                                }

                                String path = loc.getPath();
                                String fileName = path.substring(path.lastIndexOf('/') + 1);
                                Matcher m = FILE_PATTERN.matcher(fileName);

                                if (!m.matches()) {
                                    return;
                                }

                                String base = m.group(1);
                                boolean shiny = m.group(2) != null;
                                String mode = m.group(3);

                                if ("super".equals(mode)) {
                                    supers.add(base);
                                    (shiny ? superShiny : superNormal).put(base, loc);
                                } else {
                                    hypers.add(base);
                                    (shiny ? hyperShiny : hyperNormal).put(base, loc);
                                }
                            });
                } catch (Exception e) {
                    // One bad/partial pack (e.g. a stale cached copy) shouldn't wipe out textures
                    // we already picked up from a different matching pack.
                    RCobblemonCompanionClient.LOGGER.warn(
                            "{} Skipped unreadable Roanoke-named resource pack '{}' during Super/Hyper scan.",
                            RCobblemonCompanionClient.LOG_PREFIX, safePackId(pack), e);
                }
            }

            speciesWithSuper = supers;
            speciesWithHyper = hypers;
            superNormalTextures = superNormal;
            superShinyTextures = superShiny;
            hyperNormalTextures = hyperNormal;
            hyperShinyTextures = hyperShiny;

            // Cobblemon rebuilds its own resolver map from scratch on every reload, wiping any
            // variations we'd previously injected into it — so drop our "already injected"
            // tracking too, and let SuperHyperResolverInjector re-inject lazily next time each
            // species is actually shown in the Pokedex preview.
            SuperHyperResolverInjector.clearInjectedTracking();

            RCobblemonCompanionClient.LOGGER.info(
                    "{} Super/Hyper texture scan complete: {} species with Super, {} species with Hyper",
                    RCobblemonCompanionClient.LOG_PREFIX, supers.size(), hypers.size());

        } catch (Exception e) {
            // Never let a scan problem (missing/partial pack, unexpected file layout, etc.) crash
            // the client or block the rest of resource loading.
            RCobblemonCompanionClient.LOGGER.warn(
                    "{} Super/Hyper texture scan failed — disabling Super/Hyper previews for this session.",
                    RCobblemonCompanionClient.LOG_PREFIX, e);
            speciesWithSuper = Collections.emptySet();
            speciesWithHyper = Collections.emptySet();
            superNormalTextures = Collections.emptyMap();
            superShinyTextures = Collections.emptyMap();
            hyperNormalTextures = Collections.emptyMap();
            hyperShinyTextures = Collections.emptyMap();
        }
    }
}