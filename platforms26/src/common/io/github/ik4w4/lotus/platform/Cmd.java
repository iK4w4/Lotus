package io.github.ik4w4.lotus.platform;
import com.mojang.brigadier.arguments.ArgumentType;
import com.mojang.brigadier.arguments.LongArgumentType;
import com.mojang.brigadier.arguments.StringArgumentType;
import com.mojang.brigadier.builder.RequiredArgumentBuilder;
import com.mojang.brigadier.suggestion.SuggestionProvider;
import net.minecraft.commands.CommandSourceStack;
import net.minecraft.commands.Commands;
import net.minecraft.server.level.ServerPlayer;
import java.util.List;
/** Shared command helpers: case-insensitive players, tab-complete, usage.
 *  Lives in LotusCore jar; sibling modules depend on Core. */
public final class Cmd {
  private Cmd(){}
  public static final SuggestionProvider<CommandSourceStack> PLAYERS = wrap(
      (ctx, builder) -> {
        if (Lotus.server != null)
          Lotus.server.getPlayerList().getPlayers()
              .forEach(p -> builder.suggest(p.getScoreboardName()));
        return builder.buildFuture();
      });
  public static SuggestionProvider<CommandSourceStack> list(String... values) {
    List<String> v = List.of(values);
    return wrap((ctx, builder) -> { String rem=builder.getRemaining().toLowerCase();
        v.forEach(x -> { if (x.toLowerCase().startsWith(rem)) builder.suggest(x); });
        return builder.buildFuture(); });
  }


  /** 26.4.1 requires serializable suggestion wrapper; 26.3 plain lambda. */
  @SuppressWarnings("unchecked")
  static SuggestionProvider<CommandSourceStack> wrap(
      SuggestionProvider<CommandSourceStack> inner) {
    try {
      Class<?> iface = Class.forName(
          "net.minecraft.commands.suggestions.ServerOnlyCustomSuggestion");
      Object proxy = java.lang.reflect.Proxy.newProxyInstance(
          Cmd.class.getClassLoader(), new Class<?>[]{iface},
          (pr, method, args) -> {
            if (method.getName().equals("generate") && args != null && args.length == 3)
              return inner.getSuggestions(
                  (com.mojang.brigadier.context.CommandContext<CommandSourceStack>) args[1],
                  (com.mojang.brigadier.suggestion.SuggestionsBuilder) args[2]);
            if (method.isDefault())
              return java.lang.reflect.InvocationHandler.invokeDefault(pr, method, args);
            if (method.getName().equals("toString")) return "LotusSuggestions";
            if (method.getName().equals("hashCode")) return System.identityHashCode(pr);
            if (method.getName().equals("equals")) return pr == args[0];
            return null;
          });
      return (SuggestionProvider<CommandSourceStack>) Class.forName(
          "net.minecraft.commands.suggestions.SuggestionProviders")
          .getMethod("serverOnly", iface).invoke(null, proxy);
    } catch (ReflectiveOperationException e) { return inner; }
  }
  // 26.4.1: vanilla serializable wrappers required (raw Brigadier types crash
  // command tree sync); 26.3 has no wrapper class. Reflective pick, same API.
  private static ArgumentType<?> modern(String cls, String method, Class<?>[] sig, Object... args) {
    try {
      return (ArgumentType<?>) Class.forName("net.minecraft.commands.arguments." + cls)
          .getMethod(method, sig).invoke(null, args);
    } catch (ReflectiveOperationException e) { return null; }
  }
  @SuppressWarnings("unchecked")
  public static ArgumentType<String> wordArg() {
    ArgumentType<?> a = modern("StringArgument", "word", new Class<?>[0]);
    return a != null ? (ArgumentType<String>) a : StringArgumentType.word();
  }
  @SuppressWarnings("unchecked")
  public static ArgumentType<String> greedyArg() {
    ArgumentType<?> a = modern("StringArgument", "greedyString", new Class<?>[0]);
    return a != null ? (ArgumentType<String>) a : StringArgumentType.greedyString();
  }
  @SuppressWarnings("unchecked")
  public static ArgumentType<Long> longArg(long min) {
    ArgumentType<?> a = modern("LongArgument", "longArg", new Class<?>[]{long.class}, min);
    return a != null ? (ArgumentType<Long>) a : LongArgumentType.longArg(min);
  }
  @SuppressWarnings("unchecked")
  public static ArgumentType<Long> longArg(long min, long max) {
    ArgumentType<?> a = modern("LongArgument", "longArg", new Class<?>[]{long.class, long.class}, min, max);
    return a != null ? (ArgumentType<Long>) a : LongArgumentType.longArg(min, max);
  }
  /** Player argument with online-name tab completion. */
  public static RequiredArgumentBuilder<CommandSourceStack, String> player() {
    return Commands.argument("player", wordArg()).suggests(PLAYERS);
  }
  public static RequiredArgumentBuilder<CommandSourceStack, String> word(
      String name, String... suggestions) {
    var b = Commands.argument(name, wordArg());
    if (suggestions.length > 0) b.suggests(list(suggestions));
    return b;
  }
  /** Case-insensitive online lookup; "me" = sender. Null if not online. */
  public static ServerPlayer resolve(CommandSourceStack src, String name) {
    if (name == null) return null;
    if (name.equalsIgnoreCase("me") && src.getPlayer() != null) return src.getPlayer();
    return Lotus.playerByName(name);
  }
  public static ServerPlayer requirePlayer(CommandSourceStack src, String name) {
    ServerPlayer t = resolve(src, name);
    if (t == null) {
      String online = Lotus.server == null ? ""
          : String.join(", ", Lotus.server.getPlayerList().getPlayers().stream()
              .map(ServerPlayer::getScoreboardName).toList());
      src.sendSystemMessage(Txt.c("&c✖ Not online: &f" + name
          + (online.isEmpty() ? "" : " &7· online: &f" + online)));
    }
    return t;
  }

  /** Admin gate for .requires(): 26.4.1 needs PermissionProviderCheck
   *  (LEVEL_ADMINS, console+OP pass), 26.3 plain predicate. */
  @SuppressWarnings("unchecked")
  public static java.util.function.Predicate<CommandSourceStack> adminCheck() {
    try {
      Object level = Class.forName("net.minecraft.commands.CommandPermissionLevels")
          .getField("LEVEL_ADMINS").get(null);
      Class<?> check = Class.forName("net.minecraft.server.permissions.PermissionCheck");
      return (java.util.function.Predicate<CommandSourceStack>) Class.forName(
          "net.minecraft.server.permissions.PermissionProviderCheck")
          .getConstructor(check).newInstance(level);
    } catch (ReflectiveOperationException e) { return Cmd::admin; }
  }
  /** requires() gate for a permission node. Admin nodes keep the
   *  serializable op check for 26.4.1 tree sync; the handler must
   *  still Perm.require() so config overrides apply. Use nodes
   *  stay visible and are checked in the handler. */
  public static java.util.function.Predicate<CommandSourceStack> perm(String node) {
    return Perm.isAdminNode(node) ? adminCheck() : src -> true;
  }
  public static boolean admin(CommandSourceStack src) {
    ServerPlayer p = src.getPlayer();
    return p == null || Lotus.isOp(p); // console/RCON counts as admin
  }
  public static int usage(CommandSourceStack src, String... lines) {
    for (String l : lines) src.sendSystemMessage(Txt.c(l));
    return 1;
  }
  public static int playerOnly(CommandSourceStack src,
      java.util.function.Consumer<ServerPlayer> run) {
    ServerPlayer p = src.getPlayer();
    if (p == null) {
      src.sendSystemMessage(Txt.c("&cPlayer-only command."));
      return 0;
    }
    run.accept(p);
    return 1;
  }
}
