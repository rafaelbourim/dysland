package com.bourim.lumapad;
import java.util.Arrays;
public class LyricMatchIntegration {
  public static void main(String[] args) {
    LyricMatch.Record studio=new LyricMatch.Record("A Luz","Voz Exemplo","Edição de catálogo",180,false,"[00:04]Linha");
    LyricMatch.Record wrongArtist=new LyricMatch.Record("A Luz","Outra Voz","Álbum",180,false,"[00:04]Outra");
    LyricMatch.Record wrongDuration=new LyricMatch.Record("A Luz","Voz Exemplo","Álbum",190,false,"[00:04]Outra");
    LyricMatch.Record live=new LyricMatch.Record("A Luz - Ao Vivo","Voz Exemplo","Ao Vivo",180,false,"[00:04]Outra");
    LyricMatch.Record alternate=new LyricMatch.Record("A Luz","Voz Exemplo","Outro Álbum",180,false,"[00:04]Outra");
    if(LyricMatch.search("A Luz","Voz Exemplo","Edição de catálogo",180500,Arrays.asList(wrongArtist,wrongDuration,live,studio))==null)throw new AssertionError("exact useful");
    if(LyricMatch.search("A Luz","Voz Exemplo","Outro cadastro",180500,Arrays.asList(studio))==null)throw new AssertionError("edition fallback");
    if(LyricMatch.search("A Luz","Voz Exemplo","Outro cadastro",180500,Arrays.asList(studio,alternate))!=null)throw new AssertionError("ambiguity");
    if(LyricMatch.search("A Luz","Voz Exemplo","Álbum",180500,Arrays.asList(wrongArtist,wrongDuration,live))!=null)throw new AssertionError("recording compatibility");
    System.out.println("4 fixtures: edição alternativa, duração, artista e gravação conflitante");
  }
}
