package io.github.ik4w4.lotus.chance;

import org.junit.jupiter.api.Test;

/**
 * Surefire/JUnit bridge for the pure-logic harness. The harness itself
 * stays dependency-free so it also runs standalone / offline
 * (scripts/build-javac.sh); this class only hands it to `mvn test`.
 */
final class ChanceLogicBridgeTest {

    @Test
    void logicHarnessPasses() {
        org.junit.jupiter.api.Assertions.assertEquals(0, ChanceLogicTest.run(),
                "ChanceLogicTest reported failures");
    }
}
