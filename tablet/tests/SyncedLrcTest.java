package com.bourim.lumapad;

public final class SyncedLrcTest {
    private static int checks;
    private static void assertTrue(boolean good) {
        ++checks;
        if (!good) throw new AssertionError("check " + checks);
    }
    public static void main(String[] args) {
        SyncedLrc l = SyncedLrc.parse("[ar:Artist]\n[00:08.33] Late\n[00:01.1][00:03:10] Early\r\n[00:04.00] \n[00:07.567] Bridge\n", 9000);
        assertTrue(l != null);
        assertTrue(l.line(1099) == null);
        assertTrue("Early".equals(l.line(1100)));
        assertTrue("Early".equals(l.line(3100)));
        assertTrue(l.line(4000) == null);
        assertTrue(l.line(7566) == null);
        assertTrue("Bridge".equals(l.line(7567)));
        assertTrue("Late".equals(l.line(8330)));
        SyncedLrc offset = SyncedLrc.parse("[offset:+500]\n[00:01] shifted", 4000);
        assertTrue(offset.line(499) == null);
        assertTrue("shifted".equals(offset.line(500)));
        assertTrue(SyncedLrc.parse("[00:01]  ", 10000) == null);
        assertTrue(SyncedLrc.parse("[00:74] nonsense", 900000) == null);
        assertTrue(SyncedLrc.parse("[00:50.10] late", 10000) == null);
        assertTrue(SyncedLrc.parse("untimed text", 10000) == null);
        assertTrue(SyncedLrc.parse(new String(new char[120001]), 10000) == null);
        assertTrue(SyncedLrc.exact("Ａ  Faixa", "Artista", "Álbum", 100000,
                "a faixa", "artista", "álbum", 102.0));
        assertTrue(!SyncedLrc.exact("A Faixa", "Artista", "Álbum", 100000,
                "A Faixa (live)", "Artista", "Álbum", 100.0));
        assertTrue(!SyncedLrc.exact("A Faixa", "Artista", "Álbum", 100000,
                "A Faixa", "Artista", "Outro", 100.0));
        assertTrue(!SyncedLrc.exact("A Faixa", "Artista", "Álbum", 100000,
                "A Faixa", "Outros", "Álbum", 100.0));
        assertTrue(!SyncedLrc.exact("A Faixa", "Artista", "Álbum", 100000,
                "A Faixa", "Artista", "Álbum", 102.001));
        assertTrue(SyncedLrc.exact("A Faixa", "Artista", null, 100000,
                "A Faixa", "Artista", "Álbum", 99.9));
        assertTrue(!SyncedLrc.exact("A Faixa", "", "Álbum", 100000,
                "A Faixa", "", "Álbum", 100.0));
        System.out.println(checks + " synthetic offline assertions passed");
    }
}
