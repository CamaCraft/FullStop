package net.camacraft.fullstop.common.compat.voicechat.impl;

import de.maxhenkel.voicechat.api.ForgeVoicechatPlugin;
import de.maxhenkel.voicechat.api.VoicechatApi;
import de.maxhenkel.voicechat.api.VoicechatPlugin;
import de.maxhenkel.voicechat.api.events.ClientReceiveSoundEvent;
import de.maxhenkel.voicechat.api.events.EventRegistration;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.common.compat.voicechat.VoiceMuffle;

/**
 * Full Stop's Simple Voice Chat plugin: the blackout's muffle on the voices the player hears ({@link VoiceMuffle}).
 * Simple Voice Chat finds it by its {@link ForgeVoicechatPlugin} annotation and is the only thing that loads it, so
 * nothing here runs (or links) without Simple Voice Chat. Its id is Full Stop's mod id; Camafy's team voice plugin is
 * {@code camafy}.
 *
 * <p>It listens to the three client events that carry a decoded frame the player is about to hear (a player's voice in
 * the world, a voice at a place, and a voice with no place: groups, team voice, radios), at a low priority so that it
 * muffles what other plugins have made of the sound. Simple Voice Chat dispatches each kind by its exact class, hence
 * three registrations. The microphone's events are not listened to: what the player says goes out as it is.
 */
@ForgeVoicechatPlugin
public final class FullStopVoicePlugin implements VoicechatPlugin {
    /** After the plugins at the default priority 0: the muffle comes last, as OpenAL's filter does for game sound. */
    private static final int PRIORITY = -1000;

    @Override
    public String getPluginId() {
        return FullStop.MODID;
    }

    @Override
    public void initialize(VoicechatApi api) {
    }

    @Override
    public void registerEvents(EventRegistration registration) {
        registration.registerEvent(ClientReceiveSoundEvent.EntitySound.class, FullStopVoicePlugin::onReceive, PRIORITY);
        registration.registerEvent(ClientReceiveSoundEvent.LocationalSound.class, FullStopVoicePlugin::onReceive, PRIORITY);
        registration.registerEvent(ClientReceiveSoundEvent.StaticSound.class, FullStopVoicePlugin::onReceive, PRIORITY);
    }

    private static void onReceive(ClientReceiveSoundEvent event) {
        short[] pcm = event.getRawAudio();
        if (pcm == null) return;
        short[] out = VoiceMuffle.onFrame(event.getId(), pcm);
        if (out != pcm) event.setRawAudio(out);
    }
}
