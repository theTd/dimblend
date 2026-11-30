package dimblend.experience.chassis;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;
import static org.junit.jupiter.api.Assertions.fail;

import org.junit.jupiter.api.Test;

class ChassisSiteVersionTest {
    @Test
    void twoPlayersAtTheSameSiteOnlyGetOneAssembly() {
        var site = new ChassisSiteVersion();
        long firstPlayer = site.version();
        long secondPlayer = site.version();
        assertTrue(site.attempt(firstPlayer, () -> true));
        assertFalse(site.attempt(secondPlayer, () -> fail("stale selection reached assembly")));
    }

    @Test
    void replacementAndAssemblyFailureRetireOldTokensAndPermitFreshAttempts() {
        var site = new ChassisSiteVersion();
        long beforeReplacement = site.version();
        site.invalidate();
        assertFalse(site.attempt(beforeReplacement, () -> fail("replaced controls reached assembly")));
        long beforeFailure = site.version();
        assertFalse(site.attempt(beforeFailure, () -> false));
        assertFalse(site.attempt(beforeFailure, () -> fail("failed assembly left its token usable")));

        long beforeException = site.version();
        assertThrows(IllegalStateException.class, () -> site.attempt(beforeException, () -> {
            throw new IllegalStateException("assembly failed");
        }));
        assertTrue(site.attempt(site.version(), () -> true));
    }

    @Test
    void assemblyBlocksReentryAtThisSiteOnly() {
        var firstSite = new ChassisSiteVersion();
        var secondSite = new ChassisSiteVersion();
        assertTrue(firstSite.attempt(firstSite.version(), () -> {
            assertFalse(firstSite.attempt(firstSite.version(), () -> fail("reentrant assembly")));
            return secondSite.attempt(secondSite.version(), () -> true);
        }));
    }
}
