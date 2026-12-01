package com.campusflow.account;

import static org.junit.jupiter.api.Assertions.*;

import java.time.Clock;
import java.time.Instant;
import java.time.ZoneOffset;
import java.util.Base64;
import java.util.HashSet;
import java.util.Set;
import org.junit.jupiter.api.Test;

class InvitationTokensTest {

    @Test
    void tokensAreUrlSafeLongUniqueAndHashedWithSha256() {
        Set<String> seen = new HashSet<>();
        for (int i = 0; i < 200; i++) {
            String token = InvitationTokens.generate();
            assertTrue(seen.add(token));
            assertTrue(InvitationTokens.wellFormed(token));
            assertTrue(Base64.getUrlDecoder().decode(token).length >= 32);
            assertTrue(InvitationTokens.hash(token).matches("[0-9a-f]{64}"));
            assertNotEquals(token, InvitationTokens.hash(token));
        }
        assertEquals("ba7816bf8f01cfea414140de5dae2223b00361a396177a9cb410ff61f20015ad", InvitationTokens.hash("abc"));
    }

    @Test
    void malformedTokensAreRejectedBeforeLookup() {
        assertFalse(InvitationTokens.wellFormed(null));
        assertFalse(InvitationTokens.wellFormed(""));
        assertFalse(InvitationTokens.wellFormed("short"));
        assertFalse(InvitationTokens.wellFormed("a".repeat(43) + "!"));
        assertFalse(InvitationTokens.wellFormed("a".repeat(129)));
    }

    @Test
    void emailsAreNormalizedToTrimmedLowerCase() {
        assertEquals("anna@example.org", InvitationTokens.normalizeEmail("  Anna@Example.ORG "));
        assertEquals("", InvitationTokens.normalizeEmail(null));
    }

    @Test
    void pendingInvitationsReadAsExpiredOnlyAfterTheirDeadline() {
        Instant now = Clock.fixed(Instant.parse("2026-12-01T00:00:00Z"), ZoneOffset.UTC).instant();
        assertEquals("PENDING", InvitationService.effectiveStatus("PENDING", now.plusSeconds(1), now));
        assertEquals("EXPIRED", InvitationService.effectiveStatus("PENDING", now, now));
        assertEquals("EXPIRED", InvitationService.effectiveStatus("PENDING", now.minusSeconds(5), now));
        assertEquals("ACCEPTED", InvitationService.effectiveStatus("ACCEPTED", now.minusSeconds(5), now));
        assertEquals("REVOKED", InvitationService.effectiveStatus("REVOKED", now.minusSeconds(5), now));
    }

    @Test
    void issuedInvitationNeverPrintsItsToken() {
        var issued = new InvitationService.Issued(null, "secret-token-value");
        assertFalse(issued.toString().contains("secret-token-value"));
        var request = new RegisterRequest("A", "B", null, "pass", "en", "secret-token-value");
        assertFalse(request.toString().contains("secret-token-value"));
    }

    @Test
    void invitationCheckHasItsOwnBudgetAndDoesNotConsumeRegistrations() {
        var limiter = new AuthRateLimiter(Clock.systemUTC(), 1, 1, 10, 2);
        assertTrue(limiter.allowInvitationCheck("192.0.2.9").allowed());
        assertTrue(limiter.allowInvitationCheck("192.0.2.9").allowed());
        assertFalse(limiter.allowInvitationCheck("192.0.2.9").allowed());
        assertTrue(limiter.allow("192.0.2.9", true).allowed());
    }
}
