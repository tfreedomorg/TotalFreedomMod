package me.totalfreedom.api.rank;

import net.kyori.adventure.text.Component;
import net.kyori.adventure.text.format.NamedTextColor;

/**
 * How a nametag team shows its members: the color of their name and the text in front of it.
 */
public record TeamStyle(NamedTextColor color, Component prefix) {}
