package io.github.ik4w4.lotus.enchants;

import org.junit.jupiter.api.Test;

/**
 * Surefire/JUnit bridge for the pure-logic harness. The harness itself
 * stays dependency-free so it also runs standalone / offline
 * (scripts/build-javac.sh); this class only hands it to `mvn test`.
 */
final class EnchantsLogicBridgeTest {

    @Test
    void logicHarnessPasses() {
        // main() exits non-zero on any failed check, which fails
        // the Surefire fork; on success it returns normally.
        EnchantsLogicTest.main(new String[0]);
    }
}
