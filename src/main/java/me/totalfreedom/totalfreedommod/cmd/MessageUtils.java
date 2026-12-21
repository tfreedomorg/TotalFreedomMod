package me.totalfreedom.totalfreedommod.cmd;

import java.util.List;
import java.util.regex.Matcher;
import java.util.regex.Pattern;
import java.util.stream.Stream;

import org.bukkit.Bukkit;
import org.bukkit.command.CommandSender;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.JoinConfiguration;
import net.kyori.adventure.text.event.ClickEvent;
import net.kyori.adventure.text.event.HoverEvent;
import net.kyori.adventure.text.format.NamedTextColor;
import net.kyori.adventure.text.format.TextDecoration;
import net.kyori.adventure.text.minimessage.MiniMessage;
import net.kyori.adventure.text.minimessage.tag.resolver.Placeholder;
import net.kyori.adventure.text.minimessage.tag.resolver.TagResolver;
import net.kyori.adventure.text.minimessage.tag.standard.StandardTags;
import net.kyori.adventure.text.serializer.legacy.LegacyComponentSerializer;
import net.kyori.adventure.text.serializer.plain.PlainTextComponentSerializer;


/**
 * Utility class for formatting messages using Kyori Adventure MiniMessage.
 * Supports named colors, hex colors, click/hover events, and placeholders.
 * <p>
 * Color tags:
 * <p>
 * {@literal 
 *          <gold>text</gold>
 * 
 *          <color:#FF0000>text</color>
 *   }
 * <p>
 * Decoration tags:
 * <p>
 * {@literal
 *          <bold>text</bold>
 * 
 *          <italic>text</italic>
 * 
 *          <underlined>text</underlined>
 * 
 *          <strikethrough>text</strikethrough>
 *   }
 * <p>
 * Click/hover tags:
 * <p>
 * {@literal
 *          <click:run_command:'/stats'>text</click>
 * 
 *          <click:suggest_command:'/character '>text</click>
 * 
 *          <click:open_url:'https://example.com'>text</click>
 * 
 *          <click:copy_to_clipboard:'some value'>text</click>
 * 
 *          <hover:show_text:'<gold>Tooltip text</gold>'>text</hover>
 *   }
 * <p>
 * Placeholders (resolved at parse time):
 * <p>
 * {@literal
 *          MessageUtils.send(player, "<gold><name></gold>", Placeholder.unparsed("name", "Alice"));
 * 
 *          MessageUtils.unparsed("name", input)   → safe for player input
 * 
 *          MessageUtils.parsed("label", "<gold>trusted</gold>") → parses MiniMessage in the value
 *   }
 */
public class MessageUtils 
{
    private static final MiniMessage MM = MiniMessage.miniMessage();
    private static final PlainTextComponentSerializer PLAIN = PlainTextComponentSerializer.plainText();
    private static final Pattern TAG_PATTERN = Pattern.compile("<(/?)([ a-zA-Z_][a-zA-Z0-9_-]*)([^>]*)>");
    private static final LegacyComponentSerializer LEGACY_AMPERSAND = legacySerializer('&');
    private static final LegacyComponentSerializer LEGACY_SECTION = legacySerializer('\u00A7');

    private static final Pattern URL_PATTERN = Pattern.compile(
            "(?i)\\b(?:https?://|www\\.)[-a-z0-9+&@#/%?=~_|!:,.;]*[-a-z0-9+&@#/%=~_|]");

    private static final TagResolver COLOR_TAGS = TagResolver.resolver(
            StandardTags.color(),
            StandardTags.gradient(),
            StandardTags.rainbow(),
            StandardTags.transition(),
            StandardTags.pride());
    private static final TagResolver DECORATION_TAGS = StandardTags.decorations();

    private static final MiniMessage MM_FULL = MiniMessage.builder()
            .tags(TagResolver.resolver(COLOR_TAGS, DECORATION_TAGS, StandardTags.reset())).build();
    private static final MiniMessage MM_COLORS = MiniMessage.builder()
            .tags(TagResolver.resolver(COLOR_TAGS, StandardTags.reset())).build();
    private static final MiniMessage MM_DECORATIONS = MiniMessage.builder()
            .tags(TagResolver.resolver(DECORATION_TAGS, StandardTags.reset())).build();

    private MessageUtils() 
    {
        throw new IllegalAccessError("Utility class");
    }

    /**
     * Creates an unparsed placeholder.
     * 
     * @param key Placeholder key to be used in the MiniMessage string
     * @param value Value to be used as the placeholder
     * @return A TagResolver for the unparsed placeholder
     */
    public static TagResolver unparsed(String key, String value) 
    {
        return Placeholder.unparsed(key, value);
    }

    /**
     * For internal use only. 
     * Parses the value as MiniMessage, so it can contain formatting tags. 
     * Use with trusted input only.
     * 
     * @param key Placeholder key to be used in the MiniMessage string
     * @param miniMessageValue MiniMessage string to be parsed as the placeholder value
     * @return A TagResolver for the parsed placeholder
     */
    public static TagResolver parsed(String key, String miniMessageValue) 
    {
        return Placeholder.parsed(key, miniMessageValue);
    }

    /**
     * For internal use only. 
     * Accepts a Component as the placeholder value, allowing for complex formatting and events.
     * Use with trusted input only, as the Component may contain unescaped player input.
     * 
     * @param key Placeholder key to be used in the MiniMessage string
     * @param value Component to be used as the placeholder value
     * @return A TagResolver for the component placeholder
     */
    public static TagResolver component(String key, Component value) 
    {
        return Placeholder.component(key, value);
    }

    /**
     * Creates a placeholder that joins {@code items} the way {@link JoinConfiguration#commas(boolean)}
     * would (comma-separated, with "and" before the last item), each styled in {@code color}.
     * MiniMessage has no built-in tag for this, so command code should reach for this instead of
     * hand-joining/building Components itself.
     *
     * @param key Placeholder key to be used in the MiniMessage string
     * @param items Items to join
     * @param color Color applied to each item
     * @return A TagResolver for the joined, styled list
     */
    public static TagResolver joinedList(String key, List<String> items, NamedTextColor color)
    {
        List<Component> parts = items.stream().<Component>map(item -> Component.text(item, color)).toList();
        return Placeholder.component(key, Component.join(JoinConfiguration.commas(true), parts));
    }

    /**
     * Like {@link #joinedList}, but for items that are already built/styled Components (e.g. one
     * per-player segment with its own rank color) instead of plain strings sharing one color.
     *
     * @param key Placeholder key to be used in the MiniMessage string
     * @param items Already-styled Components to join
     * @return A TagResolver for the joined list
     */
    public static TagResolver joinedComponents(String key, List<Component> items)
    {
        return Placeholder.component(key, Component.join(JoinConfiguration.commas(true), items));
    }

    /**
     * Parses a MiniMessage string into a Component.
     * Automatically escapes angle brackets that are not valid MiniMessage tags (e.g., <exp>, <user1>).
     * <p>
     * Multi-line messages built with a Java text block ({@code """..."""}) keep their embedded
     * newline bytes, which MiniMessage preserves and renders as line breaks in the output. To
     * omit the newline before the closing {@code """} (e.g. when only using the text block for
     * indentation), end the last line with a trailing {@code \}.
     *
     * @param miniMessage MiniMessage string to be parsed
     * @return Parsed Component
     */
    public static Component parse(String miniMessage)
    {
        if (miniMessage == null)
            throw new IllegalArgumentException("MiniMessage string cannot be null");

        final String escaped = escapeUnknownTags(miniMessage);
        return addLinks(MM.deserialize(escaped));
    }

    /**
     * Parses a MiniMessage string with additional TagResolvers.
     * Automatically escapes angle brackets that are not valid MiniMessage tags (e.g., <exp>, <user1>).
     * Useful for including placeholders in the MiniMessage string.
     * <p>
     * Multi-line messages built with a Java text block ({@code """..."""}) keep their embedded
     * newline bytes, which MiniMessage preserves and renders as line breaks in the output. To
     * omit the newline before the closing {@code """} (e.g. when only using the text block for
     * indentation), end the last line with a trailing {@code \}.
     *
     * @param miniMessage MiniMessage string to be parsed
     * @param resolvers Additional TagResolvers to resolve placeholders in the MiniMessage
     * @return Parsed Component with placeholders resolved
     */
    public static Component parse(String miniMessage, TagResolver... resolvers)
    {
        if (miniMessage == null)
            throw new IllegalArgumentException("MiniMessage string cannot be null");

        final String escaped = escapeUnknownTags(miniMessage, resolvers);
        return addLinks(MM.deserialize(escaped, resolvers));
    }

    /**
     * Sends a MiniMessage string to a CommandSender.
     * 
     * @param sender CommandSender to send the message to
     * @param miniMessage MiniMessage string to be sent
     */
    public static void send(CommandSender sender, String miniMessage) 
    {
        sender.sendMessage(parse(miniMessage));
    }

    /**
     * Sends a MiniMessage string with placeholders to a CommandSender.
     * 
     * @param sender CommandSender to send the message to
     * @param miniMessage MiniMessage string to be sent
     * @param resolvers Additional TagResolvers to resolve placeholders in the MiniMessage
     */
    public static void send(CommandSender sender, String miniMessage, TagResolver... resolvers) 
    {
        sender.sendMessage(parse(miniMessage, resolvers));
    }

    /**
     * Broadcasts a MiniMessage string to all players on the server().
     * 
     * @param miniMessage MiniMessage string to be broadcasted
     */
    public static void broadcast(String miniMessage) 
    {
        Bukkit.broadcast(parse(miniMessage));
    }

    /**
     * Broadcasts a MiniMessage string with placeholders to all players on the server().
     * 
     * @param miniMessage MiniMessage string to be broadcasted
     * @param resolvers Additional TagResolvers to resolve placeholders in the MiniMessage
     */
    public static void broadcast(String miniMessage, TagResolver... resolvers) 
    {
        Bukkit.broadcast(parse(miniMessage, resolvers));
    }

    /**
     * Sends a MiniMessage string to the console.
     * 
     * @param miniMessage MiniMessage string to be sent
     */
    public static void console(String miniMessage) 
    {
        Bukkit.getConsoleSender().sendMessage(parse(miniMessage));
    }

    /**
     * Converts a Component into a plain text string, stripping all formatting and events.
     * 
     * @param component Component to be converted
     * @return Plain text string
     */
    public static String toPlainText(Component component) 
    {
        return component == null ? "" : PLAIN.serialize(component);
    }

    /**
     * Converts a MiniMessage string into a plain text string, stripping all formatting and events.
     * 
     * @param miniMessage MiniMessage string to be converted
     * @return Plain text string
     */
    public static String toPlainText(String miniMessage) 
    {
        return PLAIN.serialize(parse(miniMessage));
    }

    /**
     * Wraps text in a hex color tag. Accepts with or without '#'.
     * 
     * @param hex Hex color code
     * @param text Text to be wrapped in the color
     * @return Text wrapped in a hex color tag
     */
    public static String hex(String hex, String text) 
    {
        String clean = hex.startsWith("#") ? hex.substring(1) : hex;
        return "<color:#" + clean + ">" + text + "</color>";
    }

    /**
     * Converts legacy color codes (&a, §a) to Component.
     *
     * @param legacy The legacy string with color codes
     * @return Component representation
     */
    public static Component legacyToComponent(String legacy)
    {
        if (legacy == null)
        {
            return Component.empty();
        }
        return LEGACY_AMPERSAND.deserialize(legacy);
    }

    public static Component addLinks(Component component)
    {
        if (component == null)
        {
            return Component.empty();
        }
        return component.replaceText(builder -> builder
                .match(URL_PATTERN)
                .replacement((result, text) ->
                {
                    final String url = result.group();
                    final String href = url.regionMatches(true, 0, "http", 0, 4) ? url : "https://" + url;
                    return text.clickEvent(ClickEvent.openUrl(href))
                            .hoverEvent(HoverEvent.showText(Component.text("Open " + href)))
                            .decorate(TextDecoration.UNDERLINED);
                }));
    }

    /**
     * Converts Component back to legacy format for compatibility.
     *
     * @param component The Component to convert
     * @return Legacy string with color codes
     */
    public static String componentToLegacy(Component component)
    {
        if (component == null)
        {
            return "";
        }
        return LEGACY_AMPERSAND.serialize(component);
    }

    /**
     * Converts Component back to legacy format using § codes (for console/chat format).
     * Use this when the output needs § codes instead of & codes.
     *
     * @param component The Component to convert
     * @return Legacy string with § color codes
     */
    public static String componentToLegacySection(Component component)
    {
        if (component == null)
        {
            return "";
        }
        return LEGACY_SECTION.serialize(component);
    }

    /**
     * True if any inherited component applies an explicit color/decoration.
     */
    public static boolean hasVisualStyle(Component component)
    {
        if (component == null)
        {
            return false;
        }
        if (component.style().color() != null)
        {
            return true;
        }
        for (TextDecoration decoration : TextDecoration.values())
        {
            if (component.decoration(decoration) == TextDecoration.State.TRUE)
            {
                return true;
            }
        }
        for (Component child : component.children())
        {
            if (hasVisualStyle(child))
            {
                return true;
            }
        }
        return false;
    }

    /**
     * True if {@code text} contains visible characters after stripping legacy colour/format
     * codes and whitespace. Used to reject nicknames that would turn up empty.
     */
    public static boolean hasVisibleText(String text)
    {
        if (text == null)
        {
            return false;
        }
        return hasVisiblePlainText(stripColor(text.replace('§', '&')));
    }

    /**
     * True if {@code component} contains visible plaintext content.
     */
    public static boolean hasVisibleText(Component component)
    {
        if (component == null)
        {
            return false;
        }
        return hasVisiblePlainText(toPlainText(component));
    }

    /**
     * Strips color codes from a string, returning plain text.
     * Replacement for ChatColor.stripColor()
     *
     * @param text The text with color codes
     * @return Plain text without color codes
     */
    public static String stripColor(String text)
    {
        if (text == null)
        {
            return "";
        }
        Component component = legacyToComponent(text);
        return PLAIN.serialize(component);
    }

    /**
     * Translates ampersand (&) color codes to legacy section (§) codes.
     * Replacement for ChatColor.translateAlternateColorCodes('&', text).
     *
     * @param text The text containing &-codes
     * @return Text with section (§) color codes
     */
    public static String translateAlternateColorCodes(String text)
    {
        if (text == null)
        {
            return "";
        }
        return LEGACY_SECTION.serialize(LEGACY_AMPERSAND.deserialize(text));
    }

    /**
     * Shared rich text formatter for display text (chat prefixes, tags, nicknames,
     * ...). Accepts legacy &/§ codes — including {@code &#rrggbb} and {@code &x&r&r&g&g&b&b}
     * (legacy hex) as well as MiniMessage.  Only non-interactive text is accepted.
     * 
     * @param input The raw text
     * @return The formatted Component
     */
    public static Component format(String input)
    {
        if (input == null)
        {
            return Component.empty();
        }
        return MM_FULL.deserialize(legacyToMiniMessage(input, true, true));
    }

    /**
     * Like {@link #format(String)} but for untrusted chat, gated by config: colours
     * (incl. hex/gradient/rainbow) and decorations are each enabled independently.
     *
     * @param input        The raw text
     * @param allowColors  Whether colour/hex/gradient/rainbow tags are permitted
     * @param allowSpecial Whether decoration tags are permitted
     * @return The formatted Component
     */
    public static Component formatChat(String input, boolean allowColors, boolean allowSpecial)
    {
        if (input == null)
        {
            return Component.empty();
        }
        if (!allowColors && !allowSpecial)
        {
            return Component.text(stripColor(input));
        }
        final String mini = legacyToMiniMessage(input, allowColors, allowSpecial);
        if (allowColors && allowSpecial)
        {
            return MM_FULL.deserialize(mini);
        }
        return (allowColors ? MM_COLORS : MM_DECORATIONS).deserialize(mini);
    }

    /**
     * Converts legacy &/§ colour and format codes (including {@code &#rrggbb} and the
     * {@code &x&r&r&g&g&b&b} hex form) into their MiniMessage equivalents, leaving any
     * literal text and existing MiniMessage tags untouched.  Codes whose category is
     * disabled are ignored.
     *
     * @param text         The text containing legacy codes
     * @param allowColors  Whether colour/hex codes are converted (otherwise dropped)
     * @param allowSpecial Whether decoration codes are converted (otherwise dropped)
     * @return Text with legacy codes converted to MiniMessage tags
     */
    public static String legacyToMiniMessage(String text, boolean allowColors, boolean allowSpecial)
    {
        if (text == null)
        {
            return "";
        }
        final StringBuilder out = new StringBuilder(text.length());
        final int len = text.length();
        for (int i = 0; i < len; i++)
        {
            final char c = text.charAt(i);
            if ((c == '&' || c == '§') && i + 1 < len)
            {
                final char next = text.charAt(i + 1);
                // &x&r&r&g&g&b&b hex form
                if (next == 'x' || next == 'X')
                {
                    final String hex = readSpigotHex(text, i);
                    if (hex != null)
                    {
                        if (allowColors)
                        {
                            out.append("<#").append(hex).append('>');
                        }
                        i += 13;
                        continue;
                    }
                }
                // &#rrggbb hex form
                if (next == '#' && i + 8 <= len && isHex(text, i + 2, 6))
                {
                    if (allowColors)
                    {
                        out.append("<#").append(text, i + 2, i + 8).append('>');
                    }
                    i += 7;
                    continue;
                }
                final char code = Character.toLowerCase(next);
                if (isColorChar(code))
                {
                    if (allowColors)
                    {
                        out.append('<').append(colorCodeName(code)).append('>');
                    }
                    i += 1;
                    continue;
                }
                if (isDecorationChar(code))
                {
                    if (allowSpecial)
                    {
                        out.append('<').append(colorCodeName(code)).append('>');
                    }
                    i += 1;
                    continue;
                }
                if (code == 'r')
                {
                    if (allowColors || allowSpecial)
                    {
                        out.append("<reset>");
                    }
                    i += 1;
                    continue;
                }
            }
            out.append(c);
        }
        return out.toString();
    }


    /**
     * Formats a string of text with legacy code conversion, MiniMessage tags, and placeholder
     * substitution in one call, doing the same logic as format().
     *
     * @param text         The text string to format
     * @param placeholders Placeholder tag resolvers, e.g. Placeholder.component("name", ...), Placeholder.unparsed("rank", ...)
     * @return The formatted Component
     */
    public static Component formatWithPlaceholders(String text, TagResolver... placeholders)
    {
        if (text == null)
        {
            return Component.empty();
        }
        final String miniMessageContent = legacyToMiniMessage(text, true, true);
        return MM_FULL.deserialize(miniMessageContent, TagResolver.resolver(placeholders));
    }
    /**
     * Escapes angle bracket sequences that are not valid MiniMessage tags.
     * Converts <exp> to \\<exp\\>, <user1> to \\<user1\\>, etc.
     * Valid MiniMessage tags are preserved.
     * 
     * @param input String potentially containing unknown tags
     * @return String with unknown tags escaped
     */
    private static String escapeUnknownTags(String input, TagResolver... tags) 
    {
        if (input == null || input.isEmpty()) return input;

        StringBuilder out = new StringBuilder();
        Matcher matcher = TAG_PATTERN.matcher(input);

        int last = 0;
        while (matcher.find()) {
            out.append(input, last, matcher.start());

            String slash = matcher.group(1);
            String tagName = matcher.group(2);
            String args = matcher.group(3) != null ? matcher.group(3) : "";
            boolean selfClosing = args.trim().endsWith("/");

            // Check if this is a valid MiniMessage tag
            boolean isValid = isValidMiniMessageTag(slash, tagName, args, selfClosing, tags);

            if (isValid) 
                out.append(matcher.group(0));

            else 
                out.append("\\<").append(slash).append(tagName).append(args).append(">");

            last = matcher.end();
        }

        out.append(input.substring(last));
        return out.toString();
    }

    /**
     * Checks if a tag is a valid MiniMessage tag. 
     * This is to make sure that if someone is for example sending command usage that has /<command> in it, it doesn't get parsed.
     * 
     * @param slash Slash indicating if it's a closing tag
     * @param tagName Name of the tag
     * @param args Arguments of the tag (e.g., :#FF0000 for color)
     * @param selfClosing Whether the tag is self-closing (ends with /)
     * @return True if the tag is a valid MiniMessage tag, false otherwise
     */
    private static boolean isValidMiniMessageTag(String slash, String tagName, String args, boolean selfClosing, TagResolver... tags) 
    {
        if (!slash.isEmpty()) 
            return true;

        String lower = tagName.toLowerCase();
        if (isStyleTag(lower) || 
            isSpecialTag(lower) || 
            isManuallySpecifiedTag(lower, tags)) 
                return true;

        return false;
    }

    /**
     * Checks if a tag is a named color (e.g., red, gold, gray).
     * 
     * @param tag Tag name
     * @return True if the tag is a named color, false otherwise
     */
    private static boolean isNamedColor(String tag) 
    {
        final String[] namedColors = 
        {
            "black", "dark_blue", "dark_green", "dark_aqua", "dark_red", "dark_purple",
            "gold", "gray", "dark_gray", "blue", "green", "aqua", "red", "light_purple",
            "yellow", "white"
        };

        return Stream.of(namedColors).anyMatch(tag::equals);
    }

    /**
     * Checks if a tag is a text decoration (bold, italic, underlined, strikethrough, obfuscated).
     * 
     * @param tag Decoration tag name
     * @return True if the tag is a decoration, false otherwise
     */
    private static boolean isDecoration(String tag) 
    {
        final String[] decorations = 
        {
            "bold", "italic", "underlined", "strikethrough", "obfuscated"
        };

        return Stream.of(decorations).anyMatch(tag::equals);
    }

    /**
     * Checks if a tag is a special interactive or self-closing tag (click/hover need an explicit
     * close; reset/newline/br are self-closing and take no content).
     *
     * @param tag Tag name
     * @return True if the tag is a special tag, false otherwise
     */
    private static boolean isSpecialTag(String tag)
    {
        final String[] specialTags =
        {
            "click", "hover", "reset", "newline", "br"
        };

        return Stream.of(specialTags).anyMatch(tag::equals);
    }

    /**
     * Checks if a tag is a style-only tag (colors, decorations).
     * Style tags can be nested and auto-closed when unclosed.
     * 
     * @param tag Tag name
     * @return True if the tag is a style tag, false otherwise
     */
    private static boolean isStyleTag(String tag) 
    {
        return isNamedColor(tag) ||
               isDecoration(tag) ||
               Stream.of("color", "gradient", "rainbow", "transition", "pride").anyMatch(tag::equals);
    }

    /**
     * Checks if a tag is a special interactive tag that must be explicitly closed.
     *
     * @param tag Tag name
     * @return True if the tag is a special tag, false otherwise
     */
    private static boolean isManuallySpecifiedTag(String tag, TagResolver[] resolvers) 
    {
        return Stream.of(resolvers).anyMatch(resolver -> resolver.has(tag));
    }

    private static LegacyComponentSerializer legacySerializer(char character)
    {
        return LegacyComponentSerializer.builder()
                .character(character)
                .hexColors()
                .useUnusualXRepeatedCharacterHexFormat()
                .build();
    }

    private static boolean hasVisiblePlainText(String plain)
    {
        if (plain == null)
        {
            return false;
        }
        final int len = plain.length();
        for (int i = 0; i < len; i++)
        {
            final char c = plain.charAt(i);
            if (c == '\u00a0' || c == '\u200b' || c == '\u200c' || c == '\u200d' || c == '\ufeff')
            {
                continue;
            }
            if (!Character.isWhitespace(c))
            {
                return true;
            }
        }
        return false;
    }

    private static String colorCodeName(char c)
    {
        switch (c)
        {
            case '0': return "black";
            case '1': return "dark_blue";
            case '2': return "dark_green";
            case '3': return "dark_aqua";
            case '4': return "dark_red";
            case '5': return "dark_purple";
            case '6': return "gold";
            case '7': return "gray";
            case '8': return "dark_gray";
            case '9': return "blue";
            case 'a': return "green";
            case 'b': return "aqua";
            case 'c': return "red";
            case 'd': return "light_purple";
            case 'e': return "yellow";
            case 'f': return "white";
            case 'k': return "obfuscated";
            case 'l': return "bold";
            case 'm': return "strikethrough";
            case 'n': return "underlined";
            case 'o': return "italic";
            case 'r': return "reset";
        }
        throw new IllegalArgumentException("Character supplied is not within range of valid character codes: '" + c + "'");
    }

    private static boolean isColorChar(char c)
    {
        return (c >= '0' && c <= '9') || (c >= 'a' && c <= 'f');
    }

    private static boolean isDecorationChar(char c)
    {
        return c == 'k' || c == 'l' || c == 'm' || c == 'n' || c == 'o';
    }

    private static boolean isHex(String s, int start, int count)
    {
        if (start + count > s.length())
        {
            return false;
        }
        for (int i = start; i < start + count; i++)
        {
            if (Character.digit(s.charAt(i), 16) < 0)
            {
                return false;
            }
        }
        return true;
    }

    // Reads a &x&r&r&g&g&b&b hex sequence beginning at index i (the & before x);
    // returns 6 hex digits (rrggbb) or NULL if the full pattern is not present.
    private static String readSpigotHex(String text, int i)
    {
        if (i + 13 >= text.length())
        {
            return null;
        }
        final StringBuilder hex = new StringBuilder(6);
        for (int p = 0; p < 6; p++)
        {
            final int base = i + 2 + p * 2;
            final char sym = text.charAt(base);
            final char dig = text.charAt(base + 1);
            if (sym != '&' && sym != '§')
            {
                return null;
            }
            if (Character.digit(dig, 16) < 0)
            {
                return null;
            }
            hex.append(dig);
        }
        return hex.toString();
    }
}
