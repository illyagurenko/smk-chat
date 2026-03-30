package com.example.demo.validation;

import org.junit.jupiter.api.Test;

import static org.junit.jupiter.api.Assertions.*;

class RoomIdValidatorTest {

    @Test
    void normalizesAndValidates() {
        assertTrue(RoomIdValidator.isValid("AbC-DeF-gh"));
        assertEquals("abc-def-gh", RoomIdValidator.normalize("AbC-DeF-gh"));
    }

    @Test
    void rejectsInvalid() {
        assertFalse(RoomIdValidator.isValid("../etc/passwd"));
        assertFalse(RoomIdValidator.isValid(""));
    }
}
