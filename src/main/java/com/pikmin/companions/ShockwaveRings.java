package com.pikmin.companions;

import java.util.ArrayList;
import java.util.Iterator;
import java.util.List;

import org.joml.Vector3f;

import net.minecraft.core.particles.DustParticleOptions;
import net.minecraft.server.level.ServerLevel;
import net.minecraftforge.event.TickEvent;
import net.minecraftforge.event.server.ServerStoppedEvent;
import net.minecraftforge.eventbus.api.SubscribeEvent;
import net.minecraftforge.fml.common.Mod;

// 衝撃波の輪が、地面に広がっていく演出(サーバーのtickごとに、輪を少しずつ広げる)
@Mod.EventBusSubscriber(modid = PikminCompanionsMod.MODID)
public class ShockwaveRings {

    // 輪が最大まで広がるのにかかる時間(tick)
    private static final int DURATION = 8;

    private static final List<Ring> RINGS = new ArrayList<>();

    private static class Ring {
        final ServerLevel level;
        final double x;
        final double y;
        final double z;
        final double radius;
        final DustParticleOptions dust;
        int age = 0;

        Ring(ServerLevel level, double x, double y, double z, double radius, int rgb) {
            this.level = level;
            this.x = x;
            this.y = y;
            this.z = z;
            this.radius = radius;
            this.dust = new DustParticleOptions(new Vector3f(
                    ((rgb >> 16) & 255) / 255.0F,
                    ((rgb >> 8) & 255) / 255.0F,
                    (rgb & 255) / 255.0F), 1.4F);
        }
    }

    // 輪を出す。中心(x, y, z)から、radius まで広がる
    public static void spawn(ServerLevel level, double x, double y, double z, double radius, int rgb) {
        RINGS.add(new Ring(level, x, y, z, radius, rgb));
    }

    @SubscribeEvent
    public static void onServerTick(TickEvent.ServerTickEvent event) {
        if (event.phase != TickEvent.Phase.END || RINGS.isEmpty()) {
            return;
        }
        Iterator<Ring> it = RINGS.iterator();
        while (it.hasNext()) {
            Ring ring = it.next();
            ring.age++;
            double r = ring.radius * ring.age / DURATION;
            int points = Math.max(10, (int) (r * 16));
            for (int i = 0; i < points; i++) {
                double angle = Math.PI * 2.0D * i / points;
                ring.level.sendParticles(ring.dust,
                        ring.x + Math.cos(angle) * r, ring.y, ring.z + Math.sin(angle) * r,
                        1, 0.0D, 0.0D, 0.0D, 0.0D);
            }
            if (ring.age >= DURATION) {
                it.remove();
            }
        }
    }

    @SubscribeEvent
    public static void onServerStopped(ServerStoppedEvent event) {
        RINGS.clear();
    }
}