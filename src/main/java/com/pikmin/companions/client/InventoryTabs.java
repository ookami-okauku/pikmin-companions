package com.pikmin.companions.client;

import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.function.Supplier;

import org.lwjgl.glfw.GLFW;

import com.pikmin.companions.PikminCompanionsMod;
import com.pikmin.companions.FarmClientData;
import com.pikmin.companions.FarmStakeItem;
import com.pikmin.companions.LevelingClientData;
import com.pikmin.companions.LumberClientData;
import com.pikmin.companions.LumberStakeItem;
import com.pikmin.companions.PastureClientData;
import com.pikmin.companions.PastureStakeItem;
import com.pikmin.companions.LevelingStakeItem;
import com.pikmin.companions.TreasureSensorItem;

import net.minecraft.client.Minecraft;
import net.minecraft.client.gui.Font;
import net.minecraft.client.gui.GuiGraphics;
import net.minecraft.client.gui.components.Button;
import net.minecraft.client.gui.components.Tooltip;
import net.minecraft.client.gui.screens.Screen;
import net.minecraft.client.gui.screens.inventory.CreativeModeInventoryScreen;
import net.minecraft.client.gui.screens.inventory.InventoryScreen;
import net.minecraft.network.chat.Component;
import net.minecraft.resources.ResourceLocation;
import net.minecraft.world.item.ItemStack;
import net.minecraft.world.item.Items;
import net.minecraftforge.api.distmarker.Dist;
import net.minecraftforge.client.event.ScreenEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// インベントリの画面などに、切り替えのタブを付ける(オッチンのバッグは、ユーザーの指定でなくした)。
// アクセサリの枠とピクミンバックパック(とそのタブ)は、ユーザーの指定でなくした。
// タブはアイコン(マウスを乗せると名前が出る)。どの画面でも、画面の左はしに、上から下へ縦に並べる。
// 見えないタブは詰める(placeTabs)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID, value = Dist.CLIENT)
public class InventoryTabs {

    // ★タブの大きさと、タブどうしのすきま
    private static final int TAB_WIDTH = 22;
    private static final int TAB_HEIGHT = 22;
    private static final int GAP = 2;
    // ★アイコンの大きさ(タブのまん中に描く。絵は 16×16 の png)
    private static final int ICON_SIZE = 16;
    // ★画面(ウィンドウ)の左上の角から、タブまでのすきま
    private static final int SCREEN_MARGIN = 4;
    // タブの画面(整地・畑の設定)の中身は、ここより右に置く(タブに重ならないように。タブの右はし + すきま8)
    public static final int CONTENT_LEFT = SCREEN_MARGIN + TAB_WIDTH + 8;
    // タブを押してから、この時間内に開いた画面で、マウスの位置を戻す(画面が切りかわると、マウスが真ん中に戻るため)
    private static final long RESTORE_WINDOW_MS = 3000L;

    private static double savedX;
    private static double savedY;
    private static long savedTime = 0L;

    // いまの画面のタブ(上から並べる順。位置を合わせるため)
    private static Screen tabScreen;
    private static final List<Button> TABS = new ArrayList<>();
    // お宝センサーのタブ(センサーを持っているときだけ出す)
    private static Button sensorTab;
    // 整地の設定のタブ(整地の杭を持っているか、予約した範囲があるときだけ出す)
    private static Button levelingTab;
    // 畑の設定のタブ(畑の杭を持っているか、畑があるときだけ出す)
    private static Button farmTab;
    // 家畜の設定のタブ(牧場の杭を持っているか、牧場があるときだけ出す)
    private static Button livestockTab;
    // 木こりの設定のタブ(木こりの杭を持っているか、範囲があるときだけ出す)
    private static Button lumberTab;
    // 保管庫の設定のタブ(保管庫の杭を持っているか、倉庫があるときだけ出す)
    private static Button storageTab;
    // 拠点の設定のタブ(拠点の杭を持っているか、拠点があるときだけ出す)
    private static Button homeTab;

    // アイコンの絵が置いてあるか(画面を開くたびに調べ直す)
    private static final Map<ResourceLocation, Boolean> ICON_EXISTS = new HashMap<>();

    @SubscribeEvent
    public static void onScreenInit(ScreenEvent.Init.Post event) {
        Screen screen = event.getScreen();
        boolean isInventory = screen instanceof InventoryScreen || screen instanceof CreativeModeInventoryScreen;
        boolean isSettings = screen instanceof PikminSettingsScreen;
        boolean isSensor = screen instanceof TreasureSensorScreen;
        boolean isLeveling = screen instanceof LevelingScreen;
        boolean isFarm = screen instanceof FarmScreen;
        boolean isLivestock = screen instanceof LivestockScreen;
        boolean isLumber = screen instanceof LumberScreen;
        boolean isStorage = screen instanceof StorageScreen;
        boolean isHome = screen instanceof HomeScreen;
        boolean isRoster = screen instanceof PikminListScreen;
        if (!isInventory && !isSettings && !isSensor && !isLeveling && !isFarm && !isLivestock && !isLumber && !isStorage && !isHome
                && !isRoster) {
            return;
        }
        restoreMouse();
        TABS.clear();
        ICON_EXISTS.clear();   // 絵を置いたあと(F3+T で読み直したあと)、画面を開き直せば出るように

        // ★タブは、ここで足した順に、上から並ぶ(いつも出るタブを先に、出たり消えたりするタブをあとに)
        // ★"〜_icon" はアイコンの絵(textures/icon/)。アイテムは、絵が見つからないときに、かわりに出す仮の絵

        // インベントリタブ(いまインベントリなら、押せない)
        addTab(event, "tab_inventory", "inventory_icon", () -> new ItemStack(Items.CHEST), InventoryTabs::openInventory, !isInventory);

        // ピクミンの設定タブ(いま設定の画面なら、押せない)
        addTab(event, "tab_settings", "pikmin_settings_icon", () -> new ItemStack(Items.COMPARATOR), InventoryTabs::openSettings, !isSettings);

        // ピクミン一覧のタブ(ユーザーの指定。いつも出る。アイコンは textures/icon/pikmin_list_icon.png、なければ名札の絵)
        addTab(event, "tab_roster", "pikmin_list_icon", () -> new ItemStack(Items.NAME_TAG), InventoryTabs::openRoster, !isRoster);

        // お宝センサーのタブ(持ち物・ホットバー・オフハンドにセンサーがあるときだけ。アイコンはセンサーの絵)
        sensorTab = addTab(event, "tab_sensor",
                new ResourceLocation(PikminCompanionsMod.MODID, "textures/item/treasure_gauge.png"),
                () -> new ItemStack(Items.COMPASS), InventoryTabs::openSensor, !isSensor);
        sensorTab.visible = hasSensor();

        // 整地の設定のタブ(ユーザーの指定。アイコンは textures/icon/leveling_icon.png、なければ整地の杭の絵)
        levelingTab = addTab(event, "tab_leveling", "leveling_icon",
                () -> new ItemStack(PikminCompanionsMod.LEVELING_STAKE.get()), InventoryTabs::openLeveling, !isLeveling);
        levelingTab.visible = showLeveling();

        // 畑の設定のタブ(ユーザーの指定。アイコンは textures/icon/farm_icon.png、なければ畑の杭の絵)
        farmTab = addTab(event, "tab_farm", "farm_icon",
                () -> new ItemStack(PikminCompanionsMod.FARM_STAKE.get()), InventoryTabs::openFarm, !isFarm);
        farmTab.visible = showFarm();

        // 家畜の設定のタブ(ユーザーの指定。アイコンは textures/icon/livestock_icon.png、なければ牧場の杭の絵)
        livestockTab = addTab(event, "tab_livestock", "livestock_icon",
                () -> new ItemStack(PikminCompanionsMod.PASTURE_STAKE.get()), InventoryTabs::openLivestock, !isLivestock);
        livestockTab.visible = showLivestock();

        // 木こりの設定のタブ(ユーザーの指定。アイコンは textures/icon/lumber_icon.png、なければ木こりの杭の絵)
        lumberTab = addTab(event, "tab_lumber", "lumber_icon",
                () -> new ItemStack(PikminCompanionsMod.LUMBER_STAKE.get()), InventoryTabs::openLumber, !isLumber);
        lumberTab.visible = showLumber();

        // 保管庫の設定のタブ(ユーザーの指定。アイコンは textures/icon/storage_icon.png、なければ保管庫の杭の絵)
        storageTab = addTab(event, "tab_storage_settings", "storage_icon",
                () -> new ItemStack(PikminCompanionsMod.STORAGE_STAKE.get()), InventoryTabs::openStorage, !isStorage);
        storageTab.visible = showStorage();

        // 拠点の設定のタブ(ユーザーの指定。アイコンは textures/icon/home_icon.png、なければ拠点の杭の絵)
        homeTab = addTab(event, "tab_home", "home_icon",
                () -> new ItemStack(PikminCompanionsMod.HOME_STAKE.get()), InventoryTabs::openHome, !isHome);
        homeTab.visible = showHome();

        tabScreen = screen;
        placeTabs();
    }

    // タブを1つ作って、画面と TABS に足す。
    // アイコンは textures/icon/<iconName>.png(ユーザー作、16×16)。見つからないときは、仮にアイテムの絵(fallback)を出す
    private static Button addTab(ScreenEvent.Init.Post event, String key, String iconName, Supplier<ItemStack> fallback,
                                 Runnable onPress, boolean active) {
        return addTab(event, key, new ResourceLocation(PikminCompanionsMod.MODID, "textures/icon/" + iconName + ".png"),
                fallback, onPress, active);
    }

    // アイコンの絵の場所を、そのまま指定する
    private static Button addTab(ScreenEvent.Init.Post event, String key, ResourceLocation icon, Supplier<ItemStack> fallback,
                                 Runnable onPress, boolean active) {
        Component name = Component.translatable("gui.pikmin_companions_mod." + key);
        Button tab = new IconTab(name, icon, fallback.get(), b -> onPress.run());
        tab.setTooltip(Tooltip.create(name));   // マウスを乗せると、名前が出る
        tab.active = active;
        event.addListener(tab);
        TABS.add(tab);
        return tab;
    }

    private static boolean iconExists(ResourceLocation icon) {
        return ICON_EXISTS.computeIfAbsent(icon,
                loc -> Minecraft.getInstance().getResourceManager().getResource(loc).isPresent());
    }

    // アイコンのタブ(ボタンの背景の上に、文字ではなくアイコンを描く)
    private static class IconTab extends Button {
        private final ResourceLocation icon;
        private final ItemStack fallback;

        IconTab(Component name, ResourceLocation icon, ItemStack fallback, Button.OnPress onPress) {
            super(0, 0, TAB_WIDTH, TAB_HEIGHT, name, onPress, DEFAULT_NARRATION);
            this.icon = icon;
            this.fallback = fallback;
        }

        @Override
        public void renderString(GuiGraphics graphics, Font font, int color) {
            int x = getX() + (getWidth() - ICON_SIZE) / 2;
            int y = getY() + (getHeight() - ICON_SIZE) / 2;
            if (iconExists(icon)) {
                graphics.blit(icon, x, y, 0, 0, ICON_SIZE, ICON_SIZE, ICON_SIZE, ICON_SIZE);
            } else {
                graphics.renderItem(fallback, x, y);
            }
        }
    }

    // 描く前に、出すタブを決めて、位置を合わせる
    @SubscribeEvent
    public static void onScreenRender(ScreenEvent.Render.Pre event) {
        if (event.getScreen() == tabScreen) {
            if (sensorTab != null) {
                sensorTab.visible = hasSensor();   // センサーがなくなったら消える(すきまは詰める)
            }
            if (levelingTab != null) {
                levelingTab.visible = showLeveling();
            }
            if (farmTab != null) {
                farmTab.visible = showFarm();
            }
            if (livestockTab != null) {
                livestockTab.visible = showLivestock();
            }
            if (lumberTab != null) {
                lumberTab.visible = showLumber();
            }
            if (storageTab != null) {
                storageTab.visible = showStorage();
            }
            if (homeTab != null) {
                homeTab.visible = showHome();
            }
            placeTabs();
        }
    }

    // どの画面でも、画面の左はしに、上から下へ縦に並べる(ユーザーの指定。画面を切りかえても同じ位置。
    // タブが小さいので、レシピ本を開いても重ならない)。見えていないタブは飛ばして、すきまを詰める(ユーザーの指定)
    private static void placeTabs() {
        int y = SCREEN_MARGIN;
        for (Button tab : TABS) {
            if (!tab.visible) {
                continue;
            }
            tab.setPosition(SCREEN_MARGIN, y);
            y += TAB_HEIGHT + GAP;
        }
    }

    // 整地の設定のタブを出すか: 持ち物に整地の杭がある、または予約した範囲がある
    private static boolean showLeveling() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!LevelingClientData.getAreas().isEmpty()) {
            return true;
        }
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.getItem() instanceof LevelingStakeItem) {
                return true;
            }
        }
        return mc.player.getOffhandItem().getItem() instanceof LevelingStakeItem;
    }

    // 畑の設定のタブを出すか: 持ち物に畑の杭がある、または畑がある
    private static boolean showFarm() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!FarmClientData.getFarms().isEmpty()) {
            return true;
        }
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.getItem() instanceof FarmStakeItem) {
                return true;
            }
        }
        return mc.player.getOffhandItem().getItem() instanceof FarmStakeItem;
    }

    // 木こりの設定のタブを出すか: 持ち物に木こりの杭がある、または範囲がある
    private static boolean showLumber() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!LumberClientData.getForests().isEmpty()) {
            return true;
        }
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.getItem() instanceof LumberStakeItem) {
                return true;
            }
        }
        return mc.player.getOffhandItem().getItem() instanceof LumberStakeItem;
    }

    // 保管庫の設定のタブを出すか: 持ち物に保管庫の杭がある、または倉庫がある
    private static boolean showStorage() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!com.pikmin.companions.StorageClientData.getWarehouses().isEmpty()) {
            return true;
        }
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.getItem() instanceof com.pikmin.companions.StorageStakeItem) {
                return true;
            }
        }
        return mc.player.getOffhandItem().getItem() instanceof com.pikmin.companions.StorageStakeItem;
    }

    // 拠点の設定のタブを出すか: 持ち物に拠点の杭がある、または拠点がある
    private static boolean showHome() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (com.pikmin.companions.HomeClientData.getBase() != null) {
            return true;
        }
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.getItem() instanceof com.pikmin.companions.HomeStakeItem) {
                return true;
            }
        }
        return mc.player.getOffhandItem().getItem() instanceof com.pikmin.companions.HomeStakeItem;
    }

    private static void openRoster() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new PikminListScreen());
    }

    private static void openHome() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new HomeScreen());
    }

    private static void openStorage() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new StorageScreen());
    }

    private static void openLumber() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new LumberScreen());
    }

    // 家畜の設定のタブを出すか: 持ち物に牧場の杭がある、または牧場がある
    private static boolean showLivestock() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return false;
        }
        if (!PastureClientData.getPastures().isEmpty()) {
            return true;
        }
        for (ItemStack stack : mc.player.getInventory().items) {
            if (stack.getItem() instanceof PastureStakeItem) {
                return true;
            }
        }
        return mc.player.getOffhandItem().getItem() instanceof PastureStakeItem;
    }

    // 家畜の設定の画面を開く
    private static void openLivestock() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new LivestockScreen());
    }

    // 畑の設定の画面を開く
    private static void openFarm() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new FarmScreen());
    }

    // 整地の設定の画面を開く
    private static void openLeveling() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new LevelingScreen());
    }

    private static boolean hasSensor() {
        Minecraft mc = Minecraft.getInstance();
        return mc.player != null && TreasureSensorItem.hasAny(mc.player);
    }

    // お宝センサーの設定の画面を開く(画面側だけの画面)
    private static void openSensor() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new TreasureSensorScreen());
    }

    // 開いている画面を閉じて、インベントリを開く(クリエイティブなら、クリエイティブのインベントリになる)
    static void openInventory() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new InventoryScreen(mc.player));
    }

    // ピクミンの設定の画面を開く(画面側だけの画面。開いていたバッグなどは閉じる)
    private static void openSettings() {
        Minecraft mc = Minecraft.getInstance();
        if (mc.player == null) {
            return;
        }
        saveMouse(mc);
        mc.player.closeContainer();
        mc.setScreen(new PikminSettingsScreen());
    }

    private static void saveMouse(Minecraft mc) {
        savedX = mc.mouseHandler.xpos();
        savedY = mc.mouseHandler.ypos();
        savedTime = System.currentTimeMillis();
    }

    // 覚えておいた位置に、マウスを戻す
    private static void restoreMouse() {
        if (savedTime == 0L || System.currentTimeMillis() - savedTime > RESTORE_WINDOW_MS) {
            savedTime = 0L;
            return;
        }
        savedTime = 0L;
        GLFW.glfwSetCursorPos(Minecraft.getInstance().getWindow().getWindow(), savedX, savedY);
    }
}
