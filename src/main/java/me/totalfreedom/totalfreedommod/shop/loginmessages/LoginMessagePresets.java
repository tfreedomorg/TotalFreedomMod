package me.totalfreedom.totalfreedommod.shop.loginmessages;

import java.util.Comparator;
import java.util.List;

public final class LoginMessagePresets
{
    public static final List<LoginMessagePreset> ALL = List.of(
            new LoginMessagePreset(
                    "determination",
                    "<aqua>Seeing <name> log on... it fills you with determination.",
                    1500),
            new LoginMessagePreset(
                    "wild-rank",
                    "<aqua>A wild <name> appears!",
                    1500),
            new LoginMessagePreset(
                    "bloody-finger",
                    "<red>Invaded by Bloody Finger <name>!",
                    5000),
            new LoginMessagePreset(
                    "mole",
                    "<aqua><name> is the mole!",
                    1000),
            new LoginMessagePreset(
                    "joined-the-battle",
                    "<aqua><name> has joined the battle!",
                    1500),
            new LoginMessagePreset(
                    "not-the-impostor",
                    "<aqua><name> was not the impostor. They were just here to log on.",
                    1500),
            new LoginMessagePreset(
                    "creeper",
                    "<aqua>A creeper? Worse. It's <name>.",
                    1500),
            new LoginMessagePreset(
                    "achievement",
                    "<aqua>Achievement Get: witness <name> logging on",
                    1500),
            new LoginMessagePreset(
                    "additional-name",
                    "<aqua>You must construct additional <name>s",
                    1000),
            new LoginMessagePreset(
                    "log-in-ineffective",
                    "<aqua><name> used Log In! It's not very effective...",
                    1500),
            new LoginMessagePreset(
                    "quest-started",
                    "<aqua>Wait no longer, <name> has arrived.",
                    1500),
            new LoginMessagePreset(
                    "hide-your-builds",
                    "<aqua><name> has spawned. Hide your builds.",
                    1000),
            new LoginMessagePreset(
                    "found-the-server",
                    "<aqua>Oh no. <name> found the server again.",
                    1000),
            new LoginMessagePreset(
                    "lower-expectations",
                    "<aqua><name> does not know World Edit.",
                    1000),
            new LoginMessagePreset(
                    "act-normal",
                    "<aqua>Everyone act normal, <name> just walked in.",
                    1500),
            new LoginMessagePreset(
                    "paid-announcement",
                    "<gold><name> paid 5000 and all they got was this preset login message.",
                    5000),
            new LoginMessagePreset(
                    "nobody-asked",
                    "<aqua><name> has arrived, and nobody asked",
                    1000),
            new LoginMessagePreset(
                    "highway-to-hell",
                    "<aqua><name> took the Highway to Hell and ended up here",
                    1500),
            new LoginMessagePreset(
                    "become-my-blade",
                    "<aqua>Oh <name>, become my blade once more.",
                    1500))
            .stream()
            .sorted(Comparator.comparingInt(LoginMessagePreset::price))
            .toList();

    private LoginMessagePresets()
    {
    }
}
