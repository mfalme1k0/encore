package com.marquee.http;

import static org.junit.jupiter.api.Assertions.assertEquals;

import org.junit.jupiter.api.Test;

/** Unit tests for Accept header content negotiation. */
class ContentNegotiationTest {

    @Test
    void noAcceptHeaderReturnsJson() {
        assertEquals(ContentNegotiation.Format.JSON, ContentNegotiation.negotiate((String) null));
        assertEquals(ContentNegotiation.Format.JSON, ContentNegotiation.negotiate(""));
        assertEquals(ContentNegotiation.Format.JSON, ContentNegotiation.negotiate("   "));
    }

    @Test
    void starStarAcceptReturnsJson() {
        assertEquals(ContentNegotiation.Format.JSON, ContentNegotiation.negotiate("*/*"));
    }

    @Test
    void applicationJsonReturnsJson() {
        assertEquals(ContentNegotiation.Format.JSON, ContentNegotiation.negotiate("application/json"));
    }

    @Test
    void textHtmlReturnsHtml() {
        assertEquals(ContentNegotiation.Format.HTML, ContentNegotiation.negotiate("text/html"));
    }

    @Test
    void htmlPreferredOverJson() {
        assertEquals(ContentNegotiation.Format.HTML,
                ContentNegotiation.negotiate("text/html;q=0.9, application/json;q=0.1"));
    }

    @Test
    void jsonPreferredOverHtml() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("application/json;q=0.9, text/html;q=0.1"));
    }

    @Test
    void qZeroExcludesHtml() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("text/html;q=0, application/json;q=1"));
    }

    @Test
    void qZeroExcludesJson() {
        assertEquals(ContentNegotiation.Format.HTML,
                ContentNegotiation.negotiate("application/json;q=0, text/html;q=1"));
    }

    @Test
    void qZeroOnWildcardExcludesBothDefaultsToJson() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("*/*;q=0"));
    }

    @Test
    void tieExactHtmlBeatsWildcardJson() {
        assertEquals(ContentNegotiation.Format.HTML,
                ContentNegotiation.negotiate("text/html;q=1, application/*;q=1"));
    }

    @Test
    void tieExactJsonBeatsWildcardHtml() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("application/json;q=1, text/*;q=1"));
    }

    @Test
    void tieBothExactJsonWins() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("text/html;q=1, application/json;q=1"));
    }

    @Test
    void tieBothWildcardJsonWins() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("*/*;q=1"));
    }

    @Test
    void realBrowserAcceptHeaderReturnsHtml() {
        String browserAccept = "text/html,application/xhtml+xml,application/xml;q=0.9,"
                + "image/avif,image/webp,*/*;q=0.8";
        assertEquals(ContentNegotiation.Format.HTML, ContentNegotiation.negotiate(browserAccept));
    }

    @Test
    void applicationXmlFallsBackToJson() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("application/xml"));
    }

    @Test
    void unsupportedMediaTypeDefaultsToJson() {
        assertEquals(ContentNegotiation.Format.JSON,
                ContentNegotiation.negotiate("text/csv"));
    }
}
