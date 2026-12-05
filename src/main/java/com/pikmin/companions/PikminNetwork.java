package com.pikmin.companions;

import net.minecraft.resources.ResourceLocation;
import net.minecraftforge.network.NetworkRegistry;
import net.minecraftforge.network.simple.SimpleChannel;

// サーバーと画面の間で、手紙(パケット)をやり取りする通り道
public class PikminNetwork {

    private static final String PROTOCOL_VERSION = "1";

    public static final SimpleChannel CHANNEL = NetworkRegistry.newSimpleChannel(
            new ResourceLocation(PikminCompanionsMod.MODID, "main"),
            () -> PROTOCOL_VERSION,
            PROTOCOL_VERSION::equals,
            PROTOCOL_VERSION::equals
    );

    private static int nextId = 0;

    // 手紙の種類を登録する。手紙を増やすときは、ここに足す
    public static void register() {
        CHANNEL.registerMessage(nextId++, OpenOnionScreenPacket.class,
                OpenOnionScreenPacket::encode,
                OpenOnionScreenPacket::decode,
                OpenOnionScreenPacket::handle);

        // ★追加: 「この数で決定」の手紙
        CHANNEL.registerMessage(nextId++, OnionConfirmPacket.class,
                OnionConfirmPacket::encode,
                OnionConfirmPacket::decode,
                OnionConfirmPacket::handle);

        // ★追加: 「投げる色」を画面に知らせる手紙
        CHANNEL.registerMessage(nextId++, ThrowHudPacket.class,
                ThrowHudPacket::encode,
                ThrowHudPacket::decode,
                ThrowHudPacket::handle);

        // 敵を振動させる手紙
        CHANNEL.registerMessage(nextId++, ShakePacket.class,
                ShakePacket::encode,
                ShakePacket::decode,
                ShakePacket::handle);

        CHANNEL.registerMessage(nextId++, FlashCooldownPacket.class,
                FlashCooldownPacket::encode, FlashCooldownPacket::decode, FlashCooldownPacket::handle);

        CHANNEL.registerMessage(nextId++, CycleTargetPacket.class,
                CycleTargetPacket::encode, CycleTargetPacket::decode, CycleTargetPacket::handle);

        CHANNEL.registerMessage(nextId++, OatchiJumpPacket.class,
                OatchiJumpPacket::encode, OatchiJumpPacket::decode, OatchiJumpPacket::handle);


        // 氷ピクミンで凍るまでの回数(サーバー → 画面。頭の上の円グラフ)
        CHANNEL.registerMessage(nextId++, IceGaugePacket.class,
                IceGaugePacket::encode, IceGaugePacket::decode, IceGaugePacket::handle);

        // ピクミンの設定(画面 → サーバー: 変えた / サーバー → 画面: いまの値)
        CHANNEL.registerMessage(nextId++, PikminSettings.SetPacket.class,
                PikminSettings.SetPacket::encode, PikminSettings.SetPacket::decode, PikminSettings.SetPacket::handle);
        CHANNEL.registerMessage(nextId++, PikminSettings.SyncPacket.class,
                PikminSettings.SyncPacket::encode, PikminSettings.SyncPacket::decode, PikminSettings.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, PikminSettings.SetExcludedPacket.class,
                PikminSettings.SetExcludedPacket::encode, PikminSettings.SetExcludedPacket::decode,
                PikminSettings.SetExcludedPacket::handle);

        // お宝センサーの設定(画面 → サーバー)
        CHANNEL.registerMessage(nextId++, TreasureSensorSettings.SetPacket.class,
                TreasureSensorSettings.SetPacket::encode, TreasureSensorSettings.SetPacket::decode,
                TreasureSensorSettings.SetPacket::handle);
        CHANNEL.registerMessage(nextId++, TreasureSensorSettings.SyncPacket.class,
                TreasureSensorSettings.SyncPacket::encode, TreasureSensorSettings.SyncPacket::decode,
                TreasureSensorSettings.SyncPacket::handle);
        // お宝センサーの探知の結果(サーバー → 画面。段階・向き・高さだけ)
        CHANNEL.registerMessage(nextId++, TreasureSensorTracker.GaugePacket.class,
                TreasureSensorTracker.GaugePacket::encode, TreasureSensorTracker.GaugePacket::decode,
                TreasureSensorTracker.GaugePacket::handle);

        // 整地の設定タブ(サーバー → 画面: 予約した範囲など / 画面 → サーバー: ボタン)
        CHANNEL.registerMessage(nextId++, LevelingArea.SyncPacket.class,
                LevelingArea.SyncPacket::encode, LevelingArea.SyncPacket::decode,
                LevelingArea.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, LevelingArea.ActionPacket.class,
                LevelingArea.ActionPacket::encode, LevelingArea.ActionPacket::decode,
                LevelingArea.ActionPacket::handle);
        // 畑(サーバー → 画面: 畑と1本目の杭)
        CHANNEL.registerMessage(nextId++, FarmArea.SyncPacket.class,
                FarmArea.SyncPacket::encode, FarmArea.SyncPacket::decode,
                FarmArea.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, FarmArea.ActionPacket.class,
                FarmArea.ActionPacket::encode, FarmArea.ActionPacket::decode,
                FarmArea.ActionPacket::handle);
        // 牧場(サーバー → 画面: 牧場と1本目の杭 / 画面 → サーバー: 家畜の設定タブのボタン)
        CHANNEL.registerMessage(nextId++, PastureArea.SyncPacket.class,
                PastureArea.SyncPacket::encode, PastureArea.SyncPacket::decode,
                PastureArea.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, PastureArea.ActionPacket.class,
                PastureArea.ActionPacket::encode, PastureArea.ActionPacket::decode,
                PastureArea.ActionPacket::handle);
        // 木こり(サーバー → 画面: 範囲と1本目の杭 / 画面 → サーバー: 木こりの設定タブのボタン)
        CHANNEL.registerMessage(nextId++, LumberData.SyncPacket.class,
                LumberData.SyncPacket::encode, LumberData.SyncPacket::decode,
                LumberData.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, LumberData.ActionPacket.class,
                LumberData.ActionPacket::encode, LumberData.ActionPacket::decode,
                LumberData.ActionPacket::handle);
        // 拠点(サーバー → 画面: 拠点・1本目の杭・住人の数 / 画面 → サーバー: 拠点の設定タブのボタン)
        CHANNEL.registerMessage(nextId++, HomeBase.SyncPacket.class,
                HomeBase.SyncPacket::encode, HomeBase.SyncPacket::decode,
                HomeBase.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, PikminRoster.RequestPacket.class,
                PikminRoster.RequestPacket::encode, PikminRoster.RequestPacket::decode, PikminRoster.RequestPacket::handle);
        CHANNEL.registerMessage(nextId++, PikminRoster.HighlightPacket.class,
                PikminRoster.HighlightPacket::encode, PikminRoster.HighlightPacket::decode, PikminRoster.HighlightPacket::handle);
        CHANNEL.registerMessage(nextId++, PikminRoster.ListPacket.class,
                PikminRoster.ListPacket::encode, PikminRoster.ListPacket::decode, PikminRoster.ListPacket::handle);
        CHANNEL.registerMessage(nextId++, HomeLog.ReportPacket.class,
                HomeLog.ReportPacket::encode, HomeLog.ReportPacket::decode,
                HomeLog.ReportPacket::handle);
        CHANNEL.registerMessage(nextId++, HomeBase.ActionPacket.class,
                HomeBase.ActionPacket::encode, HomeBase.ActionPacket::decode,
                HomeBase.ActionPacket::handle);
        // 倉庫(サーバー → 画面: 倉庫と1本目の杭)
        CHANNEL.registerMessage(nextId++, StorageData.SyncPacket.class,
                StorageData.SyncPacket::encode, StorageData.SyncPacket::decode,
                StorageData.SyncPacket::handle);
        CHANNEL.registerMessage(nextId++, StorageData.ActionPacket.class,
                StorageData.ActionPacket::encode, StorageData.ActionPacket::decode,
                StorageData.ActionPacket::handle);
        CHANNEL.registerMessage(nextId++, StorageData.CyclePacket.class,
                StorageData.CyclePacket::encode, StorageData.CyclePacket::decode,
                StorageData.CyclePacket::handle);
        // 係のまとめて任命・解任(画面 → サーバー: 畑・家畜・木こりの設定タブのボタン)
        CHANNEL.registerMessage(nextId++, WorkerAssign.BulkPacket.class,
                WorkerAssign.BulkPacket::encode, WorkerAssign.BulkPacket::decode,
                WorkerAssign.BulkPacket::handle);
        // 畑・牧場・木こりの範囲の高さ(画面 → サーバー: 高さの画面のボタン)
        CHANNEL.registerMessage(nextId++, AreaHeight.SetPacket.class,
                AreaHeight.SetPacket::encode, AreaHeight.SetPacket::decode,
                AreaHeight.SetPacket::handle);
    }
}