package com.sakurakugu.autotorch.neoforge;

import com.sakurakugu.autotorch.AutoTorch;
import com.sakurakugu.autotorch.server.LightingTaskManager;
import com.sakurakugu.autotorch.server.AutoTorchServerCommands;
import com.sakurakugu.autotorch.server.SelectionToolEvents;
import com.sakurakugu.autotorch.server.ServerConfig;
import com.sakurakugu.autotorch.server.ServerConfigNetwork;
import com.sakurakugu.autotorch.network.WorldSeedPayload;
import net.minecraft.server.level.ServerLevel;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.InteractionHand;
import net.minecraft.world.InteractionResult;
import net.neoforged.bus.api.IEventBus;
import net.neoforged.fml.ModContainer;
import net.neoforged.fml.common.Mod;
import net.neoforged.fml.config.ModConfig;
import net.neoforged.neoforge.common.NeoForge;
import net.neoforged.neoforge.event.entity.player.PlayerEvent;
import net.neoforged.neoforge.event.entity.player.PlayerInteractEvent;
import net.neoforged.neoforge.event.tick.ServerTickEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
import net.neoforged.neoforge.network.PacketDistributor;

@Mod(AutoTorch.MOD_ID)
public final class AutoTorchNeoForge {
    public AutoTorchNeoForge(IEventBus modBus, ModContainer container) {
        ServerConfig.install(NeoForgeConfigs.SERVER);
        container.registerConfig(ModConfig.Type.SERVER, NeoForgeConfigs.SERVER.spec());
        modBus.addListener(NeoForgeNetworking::register);
        ServerConfigNetwork.installSender((player, payload) -> PacketDistributor.sendToPlayer(player, payload));
        NeoForge.EVENT_BUS.addListener((RegisterCommandsEvent event) ->
                AutoTorchServerCommands.register(event.getDispatcher(), ServerConfigNetwork::broadcast));
        NeoForge.EVENT_BUS.addListener(this::onServerTick);
        NeoForge.EVENT_BUS.addListener((net.neoforged.neoforge.event.server.ServerStoppingEvent event) ->
                LightingTaskManager.stop(event.getServer()));
        NeoForge.EVENT_BUS.addListener(this::onLeftClick);
        NeoForge.EVENT_BUS.addListener(this::onRightClick);
        NeoForge.EVENT_BUS.addListener(this::onLogout);
        NeoForge.EVENT_BUS.addListener(this::onLogin);
    }

    private void onServerTick(ServerTickEvent.Post event) {
        LightingTaskManager.onServerTick(event.getServer());
    }

    private void onLeftClick(PlayerInteractEvent.LeftClickBlock event) {
        if (event.getEntity() instanceof ServerPlayer player
                && SelectionToolEvents.handlesInteraction(player, event.getItemStack())) {
            event.setCanceled(true);
        }
    }

    private void onRightClick(PlayerInteractEvent.RightClickBlock event) {
        if (event.getHand() == InteractionHand.MAIN_HAND
                && event.getEntity() instanceof ServerPlayer player
                && SelectionToolEvents.handlesInteraction(player, event.getItemStack())) {
            event.setCancellationResult(InteractionResult.SUCCESS_SERVER);
            event.setCanceled(true);
        }
    }

    private void onLogout(PlayerEvent.PlayerLoggedOutEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) SelectionToolEvents.onLogout(player);
    }

    private void onLogin(PlayerEvent.PlayerLoggedInEvent event) {
        if (event.getEntity() instanceof ServerPlayer player) {
            ServerConfigNetwork.sendConfig(player);
            PacketDistributor.sendToPlayer(player, new WorldSeedPayload(((ServerLevel) player.level()).getSeed()));
        }
    }
}
