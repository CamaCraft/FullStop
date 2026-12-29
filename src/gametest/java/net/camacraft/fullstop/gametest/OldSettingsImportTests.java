package net.camacraft.fullstop.gametest;

import com.electronwill.nightconfig.core.file.CommentedFileConfig;
import com.electronwill.nightconfig.core.io.WritingMode;
import net.camacraft.fullstop.FullStop;
import net.camacraft.fullstop.FullStopConfig;
import net.camacraft.fullstop.common.compat.LegacyWeightRS;
import net.minecraft.gametest.framework.GameTest;
import net.minecraft.gametest.framework.GameTestAssertException;
import net.minecraft.gametest.framework.GameTestHelper;
import net.minecraftforge.gametest.GameTestHolder;
import net.minecraftforge.gametest.PrefixGameTestTemplate;

import java.io.IOException;
import java.nio.file.Files;
import java.nio.file.Path;
import java.util.List;

/**
 * WeightRS's ship settings ({@link LegacyWeightRS}) in a world's own file: taken once, still there after Forge has
 * saved its loaded values, and nothing tuned in Full Stop overwritten. Opt-in with the rest:
 * {@code gradlew runGameTestServer -PshipTests -PtestOnly=OldSettingsImportTests}.
 */
@GameTestHolder(FullStop.MODID)
@PrefixGameTestTemplate(false)
public final class OldSettingsImportTests {

    @GameTest(template = "flat_48x8x48", batch = "fullstop_old_settings")
    public static void oldShipSettingsStayAfterTheImport(GameTestHelper helper) throws IOException {
        List<String> jump = FullStopConfig.SERVER.jumpImpulseMultiplier.getPath(), fall = FullStopConfig.SERVER.fallImpactMultiplier.getPath();
        List<String> version = FullStopConfig.SERVER.configVersion.getPath();
        double wanted = FullStopConfig.SERVER.jumpImpulseMultiplier.getDefault() + 0.25, tuned = FullStopConfig.SERVER.fallImpactMultiplier.getDefault() + 0.5;
        Path world = Files.createTempFile("fullstop-server", ".toml"), old = Files.createTempFile("weightrs-common", ".toml");
        Files.writeString(old, "[physics]\n\tjumpImpulseMultiplier = " + wanted + "\n\tfallImpactMultiplier = " + (tuned + 0.25) + "\n");
        try (CommentedFileConfig loaded = CommentedFileConfig.builder(world).sync().preserveInsertionOrder().autosave().writingMode(WritingMode.REPLACE).build()) {
            loaded.set(version, 0);
            loaded.set(jump, FullStopConfig.SERVER.jumpImpulseMultiplier.getDefault());
            loaded.set(fall, tuned);
            is(1, LegacyWeightRS.importInto(loaded, old), "settings taken");
            // as Forge does right after the event
            loaded.save();
            loaded.load();
            is(wanted, loaded.get(jump), "the old jump setting");
            is(tuned, loaded.get(fall), "the fall setting tuned here");
            is(LegacyWeightRS.IMPORTED_VERSION, loaded.get(version), "the version");
            is(-1, LegacyWeightRS.importInto(loaded, old), "a second import");
        } finally {
            Files.deleteIfExists(world);
            Files.deleteIfExists(old);
        }
        helper.succeed();
    }

    private static void is(Object wanted, Object found, String what) {
        if (!wanted.equals(found)) throw new GameTestAssertException(what + ": " + found + " instead of " + wanted);
    }
}
