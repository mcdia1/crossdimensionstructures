package dev.crossdimensionstructures;

import com.mojang.brigadier.CommandDispatcher;
import com.mojang.brigadier.exceptions.CommandSyntaxException;
import com.mojang.brigadier.exceptions.SimpleCommandExceptionType;
import java.util.function.Supplier;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.network.chat.Component;
import net.minecraft.world.level.Level;
import static net.minecraft.commands.Commands.*;

final class CdsCommands {
    private static GenerationScheduler get(CommandSourceStack source,Supplier<GenerationScheduler> scheduler) throws CommandSyntaxException {
        var s=scheduler.get();
        if(s==null || s.level!=source.getLevel()) throw new SimpleCommandExceptionType(
            Component.translatableWithFallback("cds.unavailable","CDS is unavailable in this world.")).create();
        return s;
    }

    static void register(CommandDispatcher<CommandSourceStack> dispatcher,Supplier<GenerationScheduler> scheduler) {
        var root=literal("cds").requires(s->s.hasPermission(2) && s.getLevel().dimension()==Level.OVERWORLD);
        root.then(literal("status").executes(c->{
            var text=get(c.getSource(),scheduler).status();
            c.getSource().sendSuccess(()->Component.literal(text),false);
            return 1;
        }));
        for(String action:new String[]{"pause","resume","cancel"}) {
            root.then(literal(action).executes(c->{
                var s=get(c.getSource(),scheduler);
                if(action.equals("cancel")) s.cancel();
                else s.pause(action.equals("pause"));
                c.getSource().sendSuccess(()->Component.translatable("cds."+action),false);
                return 1;
            }));
        }
        dispatcher.register(root);
    }
}
