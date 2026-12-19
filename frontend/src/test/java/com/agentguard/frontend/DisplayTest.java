package com.agentguard.frontend;
import com.agentguard.frontend.util.JsonValues;
import com.google.gson.JsonPrimitive;
import org.junit.jupiter.api.Test;
import static org.junit.jupiter.api.Assertions.*;
class DisplayTest {
    @Test void score() { assertEquals("87.7%", JsonValues.percentage(new JsonPrimitive(.877193))); }
    @Test void missing() { assertEquals("-", JsonValues.percentage(null)); }
}
