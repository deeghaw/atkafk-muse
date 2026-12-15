package com.automine.AutoMineMod.brain;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

class JunkPolicyTest {

    @Test
    void descartaOsInuteisPedidos() {
        assertTrue(JunkPolicy.isJunk("rotten_flesh"));
        assertTrue(JunkPolicy.isJunk("string"));
        assertTrue(JunkPolicy.isJunk("cobweb"));
        assertTrue(JunkPolicy.isJunk("spider_eye"));
        assertTrue(JunkPolicy.isJunk("fermented_spider_eye"));
        assertTrue(JunkPolicy.isJunk("bone"));
    }

    @Test
    void mantemComidaBoaArmaEFarinhaDeOsso() {
        assertFalse(JunkPolicy.isJunk("cooked_beef"));
        assertFalse(JunkPolicy.isJunk("bread"));
        assertFalse(JunkPolicy.isJunk("bow"));
        assertFalse(JunkPolicy.isJunk("arrow"));
        assertFalse(JunkPolicy.isJunk("bone_meal"));
        assertFalse(JunkPolicy.isJunk(null));
    }
}
