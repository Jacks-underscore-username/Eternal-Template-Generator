package com.author.example_mod.eternal.events;

//? if forge {
/*import net.minecraftforge.event.RegisterCommandsEvent;
import net.minecraftforge.fml.common.Mod;
import net.minecraftforge.eventbus.api.SubscribeEvent;
*///?} else if neoforge {
/*//? if <= 1.20.4 {
/^import net.neoforged.fml.common.Mod;
^///?} else {
import net.neoforged.fml.common.EventBusSubscriber;
//?}
import net.neoforged.bus.api.SubscribeEvent;
import net.neoforged.neoforge.event.RegisterCommandsEvent;
*///?}

import com.mojang.brigadier.CommandDispatcher;
import net.minecraft.server.command.CommandManager;
import net.minecraft.server.command.ServerCommandSource;
import java.util.ArrayList;


//? if forge {
/*@Mod.EventBusSubscriber(modid =/^$ mod_id_string {^/"example_mod"/^$}^/, bus = Mod.EventBusSubscriber.Bus.FORGE)
 *///?} else if neoforge {
/*//? if <= 1.20.4 {
/^@Mod.EventBusSubscriber(modid = /^¹$ mod_id_string {¹^/"example_mod"/^¹$}¹^/)
^///?} else {
@EventBusSubscriber(modid = /^$ mod_id_string {^/"example_mod"/^$}^/)
//?}
 *///?}
public class CommandRegistration {
    @FunctionalInterface
    public interface CommandRegistrationCallback {
        void run(CommandDispatcher<ServerCommandSource> dispatcher, CommandManager.RegistrationEnvironment environment);
    }

    public static class CommandRegistrationEvent implements Events.NormalizedEvent<CommandRegistrationCallback> {
        //? if forge || neoforge
        /*public ArrayList<CommandRegistrationCallback> callbacks = new ArrayList<>();*/

        @Override
        public void register(CommandRegistrationCallback callback) {
            //? if fabric {
            //? if >= 1.19 {
            net.fabricmc.fabric.api.command.v2.CommandRegistrationCallback.EVENT.register((dispatcher, registryAccess, environment) -> callback.run(dispatcher, environment));
            //?} else {
            /*net.fabricmc.fabric.api.command.v1.CommandRegistrationCallback.EVENT.register((dispatcher, dedicated) -> callback.run(dispatcher, dedicated ? CommandManager.RegistrationEnvironment.DEDICATED : CommandManager.RegistrationEnvironment.INTEGRATED));
             *///?}
            //?} else if forge || neoforge {
            /*callbacks.add(callback);
             *///?}
        }
    }

    //? if forge || neoforge {
    /*@SubscribeEvent
    private static void registerCommands(RegisterCommandsEvent event) {
        CommandDispatcher<ServerCommandSource> dispatcher = event.getDispatcher();
        //? if >= 1.19 || neoforge {
        /^CommandManager.RegistrationEnvironment environment = event.getCommandSelection();
        ^///?} else {
        CommandManager.RegistrationEnvironment environment = event.getEnvironment();
        //?}
        for (CommandRegistrationCallback callback : Events.commandRegistration.callbacks)
            callback.run(dispatcher, environment);
    }
    *///?}
}
