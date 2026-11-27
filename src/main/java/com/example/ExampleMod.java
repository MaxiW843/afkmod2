package com.example.afkmod;

import com.mojang.brigadier.Command;
import net.fabricmc.api.ModInitializer;
import net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback;
import net.fabricmc.fabric.api.entity.event.v1.ServerLivingEntityEvents;
import net.fabricmc.fabric.api.networking.v1.ServerPlayConnectionEvents;
import net.minecraft.ChatFormatting;
import net.minecraft.commands.Commands;
import net.minecraft.network.chat.Component;
import net.minecraft.server.MinecraftServer;
import net.minecraft.server.level.ServerPlayer;
import net.minecraft.world.scores.PlayerTeam;
import net.minecraft.world.scores.Scoreboard;
import net.minecraft.world.scores.Team;

import java.util.HashMap;
import java.util.HashSet;
import java.util.Map;
import java.util.Set;
import java.util.UUID;

/**
 * /afk    -> unverwundbar + nicht schiebbar
 * /afkoff -> wieder normal
 *
 * Schaden wird ueber das Fabric-Event ALLOW_DAMAGE blockiert.
 * Das Schieben wird ueber ein Scoreboard-Team mit Kollisionsregel "never" verhindert
 * (Vanilla-Mechanik, kein Mixin noetig).
 * Dasselbe Team hat Prefix "AFK (" und Suffix ")", dadurch erscheint in der
 * Tab-Liste "AFK (Spielername)".
 */
public class AfkMod implements ModInitializer {

    private static final String AFK_TEAM = "afkmod_nopush";

    /** Spieler, die gerade AFK sind. */
    private static final Set<UUID> AFK_PLAYERS = new HashSet<>();

    /** Urspruengliches Team eines Spielers (zum Wiederherstellen bei /afkoff). */
    private static final Map<UUID, String> PREVIOUS_TEAM = new HashMap<>();

    @Override
    public void onInitialize() {
        // Schaden komplett blockieren
        ServerLivingEntityEvents.ALLOW_DAMAGE.register((entity, source, amount) ->
                !(entity instanceof ServerPlayer player && AFK_PLAYERS.contains(player.getUUID())));

        // Befehle registrieren
        CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> {
            dispatcher.register(Commands.literal("afk").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                if (AFK_PLAYERS.contains(player.getUUID())) {
                    ctx.getSource().sendSuccess(
                            () -> Component.literal("Du bist bereits AFK. Mit /afkoff beendest du den Modus."), false);
                    return Command.SINGLE_SUCCESS;
                }
                enableAfk(player);
                ctx.getSource().sendSuccess(
                        () -> Component.literal("AFK-Modus an: unverwundbar und nicht schiebbar. Beenden mit /afkoff."), false);
                return Command.SINGLE_SUCCESS;
            }));

            dispatcher.register(Commands.literal("afkoff").executes(ctx -> {
                ServerPlayer player = ctx.getSource().getPlayerOrException();
                if (!AFK_PLAYERS.contains(player.getUUID())) {
                    ctx.getSource().sendSuccess(
                            () -> Component.literal("Du bist nicht im AFK-Modus."), false);
                    return Command.SINGLE_SUCCESS;
                }
                disableAfk(player);
                ctx.getSource().sendSuccess(
                        () -> Component.literal("AFK-Modus aus: du bist wieder normal verwundbar."), false);
                return Command.SINGLE_SUCCESS;
            }));
        });

        // Beim Verlassen AFK beenden, damit kein Team haengen bleibt
        ServerPlayConnectionEvents.DISCONNECT.register((handler, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (AFK_PLAYERS.contains(player.getUUID())) {
                disableAfk(player);
            }
        });

        // Falls der Server abgestuerzt ist, waehrend jemand AFK war: Team beim Beitritt aufraeumen
        ServerPlayConnectionEvents.JOIN.register((handler, sender, server) -> {
            ServerPlayer player = handler.getPlayer();
            if (!AFK_PLAYERS.contains(player.getUUID())) {
                Scoreboard scoreboard = server.getScoreboard();
                PlayerTeam team = scoreboard.getPlayersTeam(player.getScoreboardName());
                if (team != null && team.getName().equals(AFK_TEAM)) {
                    scoreboard.removePlayerFromTeam(player.getScoreboardName(), team);
                }
            }
        });
    }

    private static void enableAfk(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        Scoreboard scoreboard = server.getScoreboard();
        String name = player.getScoreboardName();

        PlayerTeam old = scoreboard.getPlayersTeam(name);
        if (old != null) {
            PREVIOUS_TEAM.put(player.getUUID(), old.getName());
        }

        PlayerTeam afkTeam = scoreboard.getPlayerTeam(AFK_TEAM);
        if (afkTeam == null) {
            afkTeam = scoreboard.addPlayerTeam(AFK_TEAM);
        }
        afkTeam.setCollisionRule(Team.CollisionRule.NEVER);
        // Anzeige in der Tab-Liste (und ueber dem Kopf): "AFK (Spielername)"
        afkTeam.setPlayerPrefix(Component.literal("AFK ("));
        afkTeam.setPlayerSuffix(Component.literal(")"));
        afkTeam.setColor(ChatFormatting.GRAY);

        scoreboard.addPlayerToTeam(name, afkTeam);
        AFK_PLAYERS.add(player.getUUID());
    }

    private static void disableAfk(ServerPlayer player) {
        MinecraftServer server = player.level().getServer();
        Scoreboard scoreboard = server.getScoreboard();
        String name = player.getScoreboardName();

        PlayerTeam afkTeam = scoreboard.getPlayerTeam(AFK_TEAM);
        if (afkTeam != null) {
            scoreboard.removePlayerFromTeam(name, afkTeam);
        }

        String previous = PREVIOUS_TEAM.remove(player.getUUID());
        if (previous != null) {
            PlayerTeam oldTeam = scoreboard.getPlayerTeam(previous);
            if (oldTeam != null) {
                scoreboard.addPlayerToTeam(name, oldTeam);
            }
        }

        AFK_PLAYERS.remove(player.getUUID());
    }
}

