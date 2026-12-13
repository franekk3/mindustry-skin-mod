package pl.playerskin;

import arc.Core;
import arc.Events;
import arc.files.Fi;
import arc.graphics.Color;
import arc.graphics.Pixmap;
import arc.graphics.Texture;
import arc.graphics.g2d.Draw;
import arc.graphics.g2d.Lines;
import arc.graphics.g2d.TextureRegion;
import arc.math.Mathf;
import arc.math.geom.Vec2;
import arc.scene.ui.ScrollPane;
import arc.scene.ui.layout.Table;
import arc.struct.Seq;
import arc.util.Log;
import arc.util.Strings;
import arc.util.Time;
import arc.util.serialization.Jval;
import mindustry.Vars;
import mindustry.game.EventType;
import mindustry.game.EventType.Trigger;
import mindustry.gen.Groups;
import mindustry.gen.Icon;
import mindustry.gen.Player;
import mindustry.gen.Tex;
import mindustry.gen.Unit;
import mindustry.graphics.Layer;
import mindustry.graphics.Pal;
import mindustry.mod.Mod;
import mindustry.type.UnitType;
import mindustry.type.UnitType.UnitEngine;
import mindustry.ui.Styles;
import mindustry.ui.dialogs.BaseDialog;

import java.io.ByteArrayOutputStream;
import java.io.InputStream;
import java.lang.reflect.Field;
import java.lang.reflect.Modifier;
import java.nio.charset.StandardCharsets;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.HashSet;
import java.util.Iterator;
import java.util.List;
import java.util.Map;
import java.util.Set;

public class PlayerSkinMod extends Mod {

    public static class SkinEntry {
        public final String name;
        public final String path;

        public SkinEntry(String name, String path) {
            this.name = name;
            this.path = path;
        }
    }

    private static class UnitTrackState {
        float lastX;
        boolean facingRight;

        UnitTrackState(float startX) {
            this.lastX = startX;
            this.facingRight = false;
        }
    }

    private static final String SETTING_SELECTED_SKIN = "playerskin.selected";
    private static final String SETTING_PLAYER_PREFIX = "playerskin.nick.";
    private static final float HOLD_SECONDS = 0.50f;
    private static final float MAX_MOVE_PX = 18f;
    private static final float HIT_RADIUS_WORLD = 14f;

    private final List<SkinEntry> skins = new ArrayList<>();
    private final Map<String, Texture> skinTexturesByPath = new HashMap<>();
    private final Map<String, TextureRegion> skinRegionsByPath = new HashMap<>();
    private int selectedIndex = 0;

    private final Map<String, Integer> sessionRandomSkinIndices = new HashMap<>();
    private final Map<Unit, UnitTrackState> unitStates = new HashMap<>();

    private Texture transparentTexture;
    private TextureRegion transparentRegion;

    private final Set<UnitType> hiddenTypesThisTick = new HashSet<>();
    private final Map<UnitType, Map<Field, TextureRegion>> savedFields = new HashMap<>();
    private final Map<UnitType, Seq<UnitEngine>> savedEngines = new HashMap<>();

    private BaseDialog skinDialog;
    private BaseDialog targetPlayerDialog;
    private boolean modsButtonAdded = false;

    private boolean holdingPointer = false;
    private float holdTimer = 0f;
    private float startScreenX = 0f;
    private float startScreenY = 0f;
    private Player heldTargetPlayer = null;
    private boolean holdTriggeredThisPress = false;
    private final Vec2 worldTouchTmp = new Vec2();

    @Override
    public void init() {
        createTransparentRegion();
        Events.on(EventType.ClientLoadEvent.class, e -> {
            loadSkinsConfig();
            String savedPath = Core.settings.getString(SETTING_SELECTED_SKIN, "");
            selectedIndex = findIndexByPath(savedPath);
            preloadAndValidateSkins();
            refreshSessionRandoms();
            hookModsMenuButton();
        });
        Events.run(Trigger.update, this::updateUnitsAndVisibility);
        Events.run(Trigger.update, this::updateHoldOnPlayer);
        Events.run(Trigger.draw, this::drawAllPlayerSkins);
    }

    private void hookModsMenuButton() {
        if (modsButtonAdded || Vars.ui == null || Vars.ui.mods == null) return;
        try {
            Vars.ui.mods.buttons.row();
            Vars.ui.mods.buttons.button("Player Skins", Icon.players, this::openSkinDialog)
                .size(180f, 64f);
            modsButtonAdded = true;
        } catch (Throwable t) {
            Log.warn("PlayerSkinMod: failed to add button to mods menu: " + t.getMessage());
        }
    }

    private void createTransparentRegion() {
        if (transparentTexture != null) {
            transparentTexture.dispose();
        }
        Pixmap px = new Pixmap(1, 1);
        px.fill(0);
        transparentTexture = new Texture(px);
        px.dispose();
        transparentRegion = new TextureRegion(transparentTexture);
    }

    private int findIndexByPath(String path) {
        if (path == null || path.isEmpty() || skins.isEmpty()) return 0;
        for (int i = 0; i < skins.size(); i++) {
            if (path.equals(skins.get(i).path)) {
                return i;
            }
        }
        return 0;
    }

    private String normalizeNick(Player p) {
        if (p == null || p.name == null) return "";
        String clean = Strings.stripColors(p.name).trim();
        return clean.isEmpty() ? p.name.trim() : clean;
    }

    private String nickSettingKey(String nick) {
        return SETTING_PLAYER_PREFIX + nick;
    }

    private Integer getSavedSkinIndexForNick(String nick) {
        if (nick == null || nick.isEmpty() || skins.isEmpty()) return null;
        String savedPath = Core.settings.getString(nickSettingKey(nick), "");
        if (savedPath == null || savedPath.isEmpty()) return null;
        for (int i = 0; i < skins.size(); i++) {
            if (savedPath.equals(skins.get(i).path)) {
                return i;
            }
        }
        return null;
    }

    private void saveSkinPathForNick(String nick, String path) {
        if (nick == null || nick.isEmpty() || path == null || path.isEmpty()) return;
        Core.settings.put(nickSettingKey(nick), path);
        Core.settings.forceSave();
    }

    private byte[] readAllBytes(InputStream in) throws Exception {
        ByteArrayOutputStream out = new ByteArrayOutputStream();
        byte[] buf = new byte[4096];
        int n;
        while ((n = in.read(buf)) != -1) {
            out.write(buf, 0, n);
        }
        return out.toByteArray();
    }

    private byte[] readResourceBytes(String path) {
        if (path == null || path.trim().isEmpty()) return null;
        String clean = path.trim();
        if (clean.startsWith("/")) {
            clean = clean.substring(1);
        }

        try (InputStream stream = getClass().getResourceAsStream("/" + clean)) {
            if (stream != null) {
                return readAllBytes(stream);
            }
        } catch (Throwable ignored) {
        }

        try {
            Fi treeFile = Vars.tree.get(clean);
            if (treeFile != null && treeFile.exists()) {
                return treeFile.readBytes();
            }
        } catch (Throwable ignored) {
        }

        try {
            Fi modDir = Vars.modDirectory.child("PlayerSkinMod").child(clean);
            if (modDir.exists()) {
                return modDir.readBytes();
            }
        } catch (Throwable ignored) {
        }

        try {
            Fi absFile = Core.files.absolute(path.trim());
            if (absFile.exists()) {
                return absFile.readBytes();
            }
        } catch (Throwable ignored) {
        }

        return null;
    }

    private void loadSkinsConfig() {
        skins.clear();

        String jsonText = null;
        try (InputStream stream = getClass().getResourceAsStream("/skins.json")) {
            if (stream != null) {
                jsonText = new String(readAllBytes(stream), StandardCharsets.UTF_8);
            }
        } catch (Throwable ignored) {
        }

        if (jsonText == null) {
            try {
                Fi extJson = Vars.modDirectory.child("PlayerSkinMod").child("skins.json");
                if (extJson.exists()) {
                    jsonText = extJson.readString("UTF-8");
                }
            } catch (Throwable ignored) {
            }
        }

        if (jsonText != null && !jsonText.trim().isEmpty()) {
            try {
                Jval root = Jval.read(jsonText);
                Jval arr = root.has("skins") ? root.get("skins") : root;
                if (arr != null && arr.isArray()) {
                    for (Jval item : arr.asArray()) {
                        String name = item.getString("name", "Character").trim();
                        String path = item.getString("path", "").trim();
                        if (!path.isEmpty()) {
                            skins.add(new SkinEntry(name, path));
                        }
                    }
                }
            } catch (Throwable t) {
                Log.err("PlayerSkinMod: failed to parse skins.json", t);
            }
        }

        if (skins.isEmpty()) {
            skins.add(new SkinEntry("Default (Example)", "sprites/player-skin.png"));
        }

        Log.info("PlayerSkinMod: loaded " + skins.size() + " entries from skins.json");
    }

    private void disposeSkinTextures() {
        for (Texture tex : skinTexturesByPath.values()) {
            if (tex != null) {
                tex.dispose();
            }
        }
        skinTexturesByPath.clear();
        skinRegionsByPath.clear();
    }

    private TextureRegion getOrLoadSkinRegion(String path) {
        if (path == null || path.isEmpty()) return null;
        if (skinRegionsByPath.containsKey(path)) {
            return skinRegionsByPath.get(path);
        }
        byte[] bytes = readResourceBytes(path);
        if (bytes == null || bytes.length == 0) {
            return null;
        }
        try {
            Pixmap pixmap = new Pixmap(bytes, 0, bytes.length);
            Texture tex = new Texture(pixmap);
            pixmap.dispose();
            TextureRegion region = new TextureRegion(tex);
            skinTexturesByPath.put(path, tex);
            skinRegionsByPath.put(path, region);
            return region;
        } catch (Throwable t) {
            Log.err("PlayerSkinMod: failed to load texture " + path, t);
            return null;
        }
    }

    private void preloadAndValidateSkins() {
        disposeSkinTextures();
        if (skins.isEmpty()) return;

        for (SkinEntry entry : skins) {
            getOrLoadSkinRegion(entry.path);
        }

        if (selectedIndex < 0 || selectedIndex >= skins.size()) {
            selectedIndex = 0;
        }

        SkinEntry chosen = skins.get(selectedIndex);
        if (getOrLoadSkinRegion(chosen.path) != null) {
            Core.settings.put(SETTING_SELECTED_SKIN, chosen.path);
            Core.settings.forceSave();
            Log.info("PlayerSkinMod: active skin -> " + chosen.name + " (" + chosen.path + ")");
        } else {
            Log.warn("PlayerSkinMod: texture file not found for '" + chosen.name + "' (" + chosen.path + ")");
        }
    }

    private String playerSessionKey(Player p) {
        if (p == null) return "";
        String nick = normalizeNick(p);
        if (!nick.isEmpty()) return "nick:" + nick;
        if (p.uuid() != null && !p.uuid().isEmpty()) {
            return "uuid:" + p.uuid();
        }
        return "id:" + p.id() + ":" + System.identityHashCode(p);
    }

    private int pickRandomSkinIndexExcluding(int excludedIdx) {
        int count = skins.size();
        if (count <= 1) return 0;

        List<Integer> candidates = new ArrayList<>(count - 1);
        for (int i = 0; i < count; i++) {
            if (i != excludedIdx) {
                candidates.add(i);
            }
        }
        if (candidates.isEmpty()) return 0;
        return candidates.get(Mathf.random(candidates.size() - 1));
    }

    private void refreshSessionRandoms() {
        sessionRandomSkinIndices.clear();
        if (skins.size() <= 1) return;

        for (Player p : Groups.player) {
            if (p == null || p == Vars.player) continue;
            String nick = normalizeNick(p);
            if (getSavedSkinIndexForNick(nick) == null) {
                sessionRandomSkinIndices.put(playerSessionKey(p), pickRandomSkinIndexExcluding(selectedIndex));
            }
        }
    }

    private int resolveSkinIndexForOtherPlayer(Player p) {
        if (skins.size() <= 1) return 0;

        String nick = normalizeNick(p);
        Integer saved = getSavedSkinIndexForNick(nick);
        if (saved != null && saved >= 0 && saved < skins.size()) {
            return saved;
        }

        String key = playerSessionKey(p);
        Integer existing = sessionRandomSkinIndices.get(key);
        if (existing == null || existing < 0 || existing >= skins.size() || existing == selectedIndex) {
            int picked = pickRandomSkinIndexExcluding(selectedIndex);
            sessionRandomSkinIndices.put(key, picked);
            return picked;
        }
        return existing;
    }

    private TextureRegion getRegionForPlayer(Player p) {
        if (skins.isEmpty()) return null;
        int idx = (p == Vars.player) ? selectedIndex : resolveSkinIndexForOtherPlayer(p);
        if (idx < 0 || idx >= skins.size()) idx = 0;
        return getOrLoadSkinRegion(skins.get(idx).path);
    }

    private void updateHoldOnPlayer() {
        if (!Vars.state.isGame()) {
            resetHoldState();
            return;
        }

        if (Vars.ui.chatfrag.shown() || Core.scene.hasDialog()) {
            resetHoldState();
            return;
        }

        boolean pointerDown = Core.input.isTouched();
        float sx = Core.input.mouseX();
        float sy = Core.input.mouseY();

        if (!pointerDown) {
            resetHoldState();
            return;
        }

        if (!holdingPointer) {
            holdingPointer = true;
            holdTimer = 0f;
            startScreenX = sx;
            startScreenY = sy;
            holdTriggeredThisPress = false;
            heldTargetPlayer = findPlayerAtScreen(sx, sy);
            return;
        }

        if (holdTriggeredThisPress || heldTargetPlayer == null) {
            return;
        }

        float moved = Mathf.dst(startScreenX, startScreenY, sx, sy);
        if (moved > MAX_MOVE_PX) {
            resetHoldState();
            holdingPointer = true;
            startScreenX = sx;
            startScreenY = sy;
            heldTargetPlayer = findPlayerAtScreen(sx, sy);
            return;
        }

        holdTimer += Time.delta / 60f;
        if (holdTimer >= HOLD_SECONDS) {
            if (!heldTargetPlayer.dead() && heldTargetPlayer.unit() != null && !heldTargetPlayer.unit().dead()) {
                holdTriggeredThisPress = true;
                if (heldTargetPlayer == Vars.player) {
                    openSkinDialog();
                } else {
                    openTargetPlayerSkinDialog(heldTargetPlayer);
                }
            } else {
                resetHoldState();
            }
        }
    }

    private void resetHoldState() {
        holdingPointer = false;
        holdTimer = 0f;
        heldTargetPlayer = null;
        holdTriggeredThisPress = false;
    }

    private Player findPlayerAtScreen(float screenX, float screenY) {
        worldTouchTmp.set(screenX, screenY);
        Core.camera.unproject(worldTouchTmp);

        Player best = null;
        float bestDist = HIT_RADIUS_WORLD;

        for (Player p : Groups.player) {
            if (p == null || p.dead()) continue;
            Unit u = p.unit();
            if (u == null || u.dead()) continue;

            float radius = Math.max(HIT_RADIUS_WORLD, u.hitSize * 0.75f);
            float d = Mathf.dst(worldTouchTmp.x, worldTouchTmp.y, u.x, u.y);
            if (d <= radius && d < bestDist) {
                bestDist = d;
                best = p;
            }
        }
        return best;
    }

    private void openTargetPlayerSkinDialog(Player target) {
        if (target == null) return;
        loadSkinsConfig();
        preloadAndValidateSkins();

        String nick = normalizeNick(target);
        Integer activeIdx = getSavedSkinIndexForNick(nick);
        int currentIdx = (activeIdx != null) ? activeIdx : resolveSkinIndexForOtherPlayer(target);

        if (targetPlayerDialog != null) {
            targetPlayerDialog.hide();
        }

        targetPlayerDialog = new BaseDialog("Skin for: " + nick);
        targetPlayerDialog.cont.clear();
        targetPlayerDialog.buttons.clear();

        Table listTable = new Table();
        listTable.defaults().pad(6f).growX();

        for (int i = 0; i < skins.size(); i++) {
            final int index = i;
            SkinEntry entry = skins.get(i);
            boolean isCurrent = (index == currentIdx);

            Table card = new Table(isCurrent ? Tex.buttonSelect : Tex.pane);
            card.margin(10f);

            TextureRegion previewRegion = getOrLoadSkinRegion(entry.path);
            if (previewRegion != null) {
                card.image(previewRegion).size(64f).padRight(14f);
            } else {
                card.table(t -> {
                    t.background(Tex.whiteui);
                    t.setColor(Color.darkGray);
                    t.add("?").color(Color.scarlet).pad(8f);
                }).size(64f).padRight(14f);
            }

            card.table(info -> {
                info.left();
                info.add(entry.name)
                    .color(isCurrent ? Pal.accent : Color.white)
                    .fontScale(1.15f)
                    .left()
                    .row();
                info.add(entry.path)
                    .color(Color.lightGray)
                    .fontScale(0.85f)
                    .left()
                    .row();
                if (activeIdx != null && index == activeIdx) {
                    info.add("Saved for nickname: " + nick)
                        .color(Pal.heal)
                        .fontScale(0.8f)
                        .left();
                } else if (isCurrent) {
                    info.add("Currently assigned")
                        .color(Pal.accent)
                        .fontScale(0.8f)
                        .left();
                }
            }).expandX().left();

            card.button("Set", Styles.flatt, () -> {
                saveSkinPathForNick(nick, entry.path);
                sessionRandomSkinIndices.remove(playerSessionKey(target));
                if (targetPlayerDialog != null) {
                    targetPlayerDialog.hide();
                }
            }).width(110f).height(46f).disabled(previewRegion == null);

            listTable.add(card).row();
        }

        ScrollPane pane = new ScrollPane(listTable, Styles.smallPane);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);

        targetPlayerDialog.cont.add(pane).width(540f).maxHeight(400f).pad(8f);

        if (activeIdx != null) {
            targetPlayerDialog.buttons.button("Reset (Random)", Icon.refresh, () -> {
                Core.settings.remove(nickSettingKey(nick));
                Core.settings.forceSave();
                sessionRandomSkinIndices.remove(playerSessionKey(target));
                if (targetPlayerDialog != null) {
                    targetPlayerDialog.hide();
                }
            }).size(220f, 54f);
        }

        targetPlayerDialog.buttons.button("Close", Icon.cancel, () -> {
            if (targetPlayerDialog != null) {
                targetPlayerDialog.hide();
            }
        }).size(160f, 54f);
        targetPlayerDialog.show();
    }

    private void openSkinDialog() {
        loadSkinsConfig();
        String currentPath = (selectedIndex >= 0 && selectedIndex < skins.size())
            ? skins.get(selectedIndex).path
            : Core.settings.getString(SETTING_SELECTED_SKIN, "");
        selectedIndex = findIndexByPath(currentPath);
        preloadAndValidateSkins();
        refreshSessionRandoms();

        if (skinDialog != null) {
            skinDialog.hide();
        }

        skinDialog = new BaseDialog("Select Character Skin");
        skinDialog.cont.clear();
        skinDialog.buttons.clear();

        Table listTable = new Table();
        listTable.defaults().pad(6f).growX();

        for (int i = 0; i < skins.size(); i++) {
            final int index = i;
            SkinEntry entry = skins.get(i);
            boolean isSelected = (index == selectedIndex);

            Table card = new Table(isSelected ? Tex.buttonSelect : Tex.pane);
            card.margin(10f);

            TextureRegion previewRegion = getOrLoadSkinRegion(entry.path);
            if (previewRegion != null) {
                card.image(previewRegion).size(64f).padRight(14f);
            } else {
                card.table(t -> {
                    t.background(Tex.whiteui);
                    t.setColor(Color.darkGray);
                    t.add("?").color(Color.scarlet).pad(8f);
                }).size(64f).padRight(14f);
            }

            card.table(info -> {
                info.left();
                info.add(entry.name)
                    .color(isSelected ? Pal.accent : Color.white)
                    .fontScale(1.15f)
                    .left()
                    .row();
                info.add(entry.path)
                    .color(Color.lightGray)
                    .fontScale(0.85f)
                    .left()
                    .row();
                if (previewRegion == null) {
                    info.add("Image file not found")
                        .color(Color.scarlet)
                        .fontScale(0.8f)
                        .left();
                } else if (isSelected) {
                    info.add("Active skin")
                        .color(Pal.heal)
                        .fontScale(0.85f)
                        .left();
                }
            }).expandX().left();

            card.button(isSelected ? "Selected" : "Select", Styles.flatt, () -> {
                selectedIndex = index;
                preloadAndValidateSkins();
                refreshSessionRandoms();
                if (skinDialog != null) {
                    skinDialog.hide();
                }
            }).width(120f).height(46f).disabled(isSelected || previewRegion == null);

            listTable.add(card).row();
        }

        ScrollPane pane = new ScrollPane(listTable, Styles.smallPane);
        pane.setScrollingDisabled(true, false);
        pane.setFadeScrollBars(false);

        skinDialog.cont.add(pane).width(540f).maxHeight(420f).pad(8f);
        skinDialog.buttons.button("Refresh", Icon.refresh, this::openSkinDialog).size(180f, 54f);
        skinDialog.buttons.button("Close", Icon.cancel, () -> {
            if (skinDialog != null) {
                skinDialog.hide();
            }
        }).size(160f, 54f);

        skinDialog.show();
    }

    private void hideTypeVisuals(UnitType type) {
        Map<Field, TextureRegion> snapshot = savedFields.computeIfAbsent(type, k -> new HashMap<>());

        Class<?> cls = type.getClass();
        while (cls != null && cls != Object.class) {
            for (Field field : cls.getDeclaredFields()) {
                int mods = field.getModifiers();
                if (Modifier.isStatic(mods) || Modifier.isFinal(mods)) continue;
                if (!TextureRegion.class.isAssignableFrom(field.getType())) continue;

                String name = field.getName();
                if ("fullIcon".equals(name) || "uiIcon".equals(name)) continue;

                try {
                    field.setAccessible(true);
                    if (!snapshot.containsKey(field)) {
                        Object currentVal = field.get(type);
                        snapshot.put(field, (TextureRegion) currentVal);
                    }
                    field.set(type, transparentRegion);
                } catch (Throwable ignored) {
                }
            }
            cls = cls.getSuperclass();
        }

        if (type.engines != null) {
            if (!savedEngines.containsKey(type)) {
                Seq<UnitEngine> copy = new Seq<>();
                copy.addAll(type.engines);
                savedEngines.put(type, copy);
            }
            type.engines.clear();
        }
    }

    private void restoreTypeVisuals(UnitType type) {
        Map<Field, TextureRegion> snapshot = savedFields.get(type);
        if (snapshot != null) {
            for (Map.Entry<Field, TextureRegion> entry : snapshot.entrySet()) {
                try {
                    Field field = entry.getKey();
                    field.setAccessible(true);
                    field.set(type, entry.getValue());
                } catch (Throwable ignored) {
                }
            }
        }

        Seq<UnitEngine> engines = savedEngines.get(type);
        if (engines != null && type.engines != null) {
            type.engines.clear();
            type.engines.addAll(engines);
        }
    }

    private void updateUnitsAndVisibility() {
        if (transparentRegion == null) {
            createTransparentRegion();
        }

        Set<UnitType> desiredHidden = new HashSet<>();
        Set<Unit> activeUnits = new HashSet<>();

        for (Player p : Groups.player) {
            if (p == null || p.dead()) continue;
            Unit u = p.unit();
            if (u == null || u.dead()) continue;

            activeUnits.add(u);
            if (p != Vars.player) {
                resolveSkinIndexForOtherPlayer(p);
            }
            if (u.type != null) {
                desiredHidden.add(u.type);
            }

            UnitTrackState state = unitStates.get(u);
            if (state == null) {
                unitStates.put(u, new UnitTrackState(u.x));
            } else {
                float dx = u.x - state.lastX;
                if (dx > 0.02f) {
                    state.facingRight = true;
                } else if (dx < -0.02f) {
                    state.facingRight = false;
                }
                state.lastX = u.x;
            }
        }

        Iterator<Unit> it = unitStates.keySet().iterator();
        while (it.hasNext()) {
            Unit tracked = it.next();
            if (!activeUnits.contains(tracked)) {
                it.remove();
            }
        }

        for (UnitType previouslyHidden : hiddenTypesThisTick) {
            if (!desiredHidden.contains(previouslyHidden)) {
                restoreTypeVisuals(previouslyHidden);
            }
        }

        for (UnitType typeToHide : desiredHidden) {
            hideTypeVisuals(typeToHide);
        }

        hiddenTypesThisTick.clear();
        hiddenTypesThisTick.addAll(desiredHidden);
    }

    private void drawMiningBeam(Unit unit) {
        if (!unit.mining() || unit.mineTile == null) return;

        float tx = unit.mineTile.worldx();
        float ty = unit.mineTile.worldy();

        float prevStroke = Lines.getStroke();
        Color prevColor = Draw.getColor().cpy();

        Draw.color(Pal.accent, 0.5f);
        Lines.stroke(2.2f);
        Lines.line(unit.x, unit.y, tx, ty);

        Draw.color(Color.white, 0.35f);
        Lines.stroke(0.9f);
        Lines.line(unit.x, unit.y, tx, ty);

        Lines.stroke(prevStroke);
        Draw.color(prevColor);
    }

    private void drawPlayerSkin(Player p, TextureRegion region) {
        if (p == null || p.dead() || region == null) return;
        Unit unit = p.unit();
        if (unit == null || unit.dead()) return;

        UnitTrackState state = unitStates.computeIfAbsent(unit, k -> new UnitTrackState(unit.x));

        float w = region.width * Draw.scl;
        float h = region.height * Draw.scl;
        float drawWidth = state.facingRight ? -w : w;

        float prevZ = Draw.z();
        float baseLayer = unit.elevation > 0.5f ? Layer.flyingUnit : Layer.groundUnit;

        Draw.z(baseLayer + 0.01f);
        drawMiningBeam(unit);

        Draw.z(baseLayer + 0.02f);
        Draw.color(Color.white);
        Draw.rect(region, unit.x, unit.y, drawWidth, h, 0f);

        Draw.z(prevZ);
    }

    private void drawAllPlayerSkins() {
        for (Player p : Groups.player) {
            if (p == null || p == Vars.player || p.dead()) continue;
            drawPlayerSkin(p, getRegionForPlayer(p));
        }

        if (Vars.player != null && !Vars.player.dead()) {
            drawPlayerSkin(Vars.player, getRegionForPlayer(Vars.player));
        }
    }
}