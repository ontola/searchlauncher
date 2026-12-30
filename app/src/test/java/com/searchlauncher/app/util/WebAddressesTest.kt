package com.searchlauncher.app.util

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class WebAddressesTest {
  @Test
  fun pageAddressDropsSchemeAndTrailingSlash() {
    assertEquals("atomic.place", displayPageAddress("https://atomic.place/"))
    assertEquals("atomic.place/docs", displayPageAddress("https://atomic.place/docs/"))
    assertEquals("atomic.place/a/b", displayPageAddress("http://atomic.place/a/b"))
    assertEquals("Example.COM/Path", displayPageAddress("HTTPS://Example.COM/Path"))
    assertEquals("atomic.place/docs/?q=1", displayPageAddress("https://atomic.place/docs/?q=1"))
    assertEquals("about:blank", displayPageAddress("  about:blank  "))
    assertEquals("", displayPageAddress("   "))
  }

  @Test
  fun recognizesMultiLabelHosts() {
    assertEquals(
      "https://ontola.staging.atomicserver.eu",
      webAddressUrl("ontola.staging.atomicserver.eu"),
    )
    assertEquals(
      "https://ontola.staging.atomicserver.eu/dashboard",
      webAddressUrl("  ontola.staging.atomicserver.eu/dashboard  "),
    )
    assertEquals(
      "https://www.ontola.staging.atomicserver.eu:8443/a?q=1#top",
      webAddressUrl("www.ontola.staging.atomicserver.eu:8443/a?q=1#top"),
    )
    assertEquals("https://a.b.c.d.e.f.example.co.uk", webAddressUrl("a.b.c.d.e.f.example.co.uk"))
  }

  @Test
  fun keepsExplicitHttpUrls() {
    assertEquals(
      "http://ontola.staging.atomicserver.eu/path",
      webAddressUrl("http://ontola.staging.atomicserver.eu/path"),
    )
    assertEquals("HTTPS://Example.COM/Path", webAddressUrl("HTTPS://Example.COM/Path"))
    assertEquals(
      "https://user:pass@example.com:8443/a/b?x=1#y",
      webAddressUrl("https://user:pass@example.com:8443/a/b?x=1#y"),
    )
    assertEquals("http://printer/admin", webAddressUrl("http://printer/admin"))
    assertEquals("http://[::1]/", webAddressUrl("http://[::1]/"))
    assertEquals("http://[2001:db8::1]:8080/path", webAddressUrl("http://[2001:db8::1]:8080/path"))
  }

  @Test
  fun recognizesLocalAndIpHosts() {
    assertEquals("http://localhost", webAddressUrl("localhost"))
    assertEquals("http://LocalHost:3000/app", webAddressUrl("LocalHost:3000/app"))
    assertEquals("http://192.168.1.1", webAddressUrl("192.168.1.1"))
    assertEquals("http://10.0.0.1:8080/status", webAddressUrl("10.0.0.1:8080/status"))
    assertEquals("http://[::1]", webAddressUrl("[::1]"))
    assertEquals("http://printer.local", webAddressUrl("printer.local"))
    assertEquals("http://my_server.internal", webAddressUrl("my_server.internal"))
    assertEquals("http://mancave.local/", webAddressUrl("mancave.local/"))
    assertEquals("http://nas.home.arpa:5000", webAddressUrl("nas.home.arpa:5000"))
    assertEquals("http://172.20.0.5", webAddressUrl("172.20.0.5"))
    assertEquals("http://100.101.102.103", webAddressUrl("100.101.102.103"))
    assertEquals("http://[fe80::1]:8080", webAddressUrl("[fe80::1]:8080"))
  }

  @Test
  fun publicHostsWithoutSchemeStayHttps() {
    assertEquals("https://8.8.8.8", webAddressUrl("8.8.8.8"))
    assertEquals("https://172.32.0.1", webAddressUrl("172.32.0.1"))
    assertEquals("https://[2001:db8::1]", webAddressUrl("[2001:db8::1]"))
    assertEquals("https://localbank.com", webAddressUrl("localbank.com"))
    assertEquals("https://mylocal.nl", webAddressUrl("mylocal.nl"))
    // An explicit scheme is always kept.
    assertEquals("https://mancave.local", webAddressUrl("https://mancave.local"))
    assertEquals("http://example.com", webAddressUrl("http://example.com"))
  }

  @Test
  fun recognizesInternationalAndPunycodeNames() {
    assertEquals("https://münchen.de", webAddressUrl("münchen.de"))
    assertEquals("https://пример.рф/путь", webAddressUrl("пример.рф/путь"))
    assertEquals("https://xn--fsqu00a.xn--0zwm56d", webAddressUrl("xn--fsqu00a.xn--0zwm56d"))
    assertEquals("https://example.com.", webAddressUrl("example.com."))
  }

  @Test
  fun leavesSearchesAndNonHttpSchemesAlone() {
    assertNull(webAddressUrl("keyboard first launcher"))
    assertNull(webAddressUrl("random query"))
    assertNull(webAddressUrl("hello"))
    assertNull(webAddressUrl("user@example.com"))
    assertNull(webAddressUrl("3.14"))
    assertNull(webAddressUrl("192.168.1"))
    assertNull(webAddressUrl("256.1.1.1"))
    assertNull(webAddressUrl("example.com:99999"))
    assertNull(webAddressUrl("ftp://example.com"))
    assertNull(webAddressUrl("http://"))
    assertNull(webAddressUrl(""))
  }
}
