package com.tungsten.fclcore.mod.curse;

import static org.junit.Assert.assertEquals;

import org.junit.After;
import org.junit.Before;
import org.junit.Test;

import java.util.Collections;
import java.util.Locale;

public class CurseForgeFileUrlTest {

    private static final String EXPECTED = "https://edge.forgecdn.net/files/4593/48/jei-1.20.1.jar";

    private Locale defaultLocale;

    @Before
    public void setUp() {
        defaultLocale = Locale.getDefault();
        // Persian formats numbers with its own digits
        Locale.setDefault(new Locale("fa", "IR"));
        assertEquals("۴۵۹۳", String.format("%d", 4593));
    }

    @After
    public void tearDown() {
        Locale.setDefault(defaultLocale);
    }

    @Test
    public void latestFileWithoutDownloadUrl() {
        CurseAddon.LatestFile file = new CurseAddon.LatestFile(4593048, 432, 238222, true, "JEI",
                "jei-1.20.1.jar", 1, 4, Collections.emptyList(), null, 0, 0, null,
                Collections.emptyList(), Collections.emptyList(), 0, false, 0);

        assertEquals(EXPECTED, file.downloadUrl());
    }

    @Test
    public void manifestFileWithoutUrl() {
        CurseManifestFile file = new CurseManifestFile(238222, 4593048, "jei-1.20.1.jar", null, true);

        assertEquals(EXPECTED, file.getUrl().toString());
    }
}
