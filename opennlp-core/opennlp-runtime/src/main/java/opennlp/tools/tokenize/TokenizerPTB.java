/*
 * Licensed to the Apache Software Foundation (ASF) under one or more
 * contributor license agreements.  See the NOTICE file distributed with
 * this work for additional information regarding copyright ownership.
 * The ASF licenses this file to You under the Apache License, Version 2.0
 * (the "License"); you may not use this file except in compliance with
 * the License. You may obtain a copy of the License at
 *
 *     http://www.apache.org/licenses/LICENSE-2.0
 *
 * Unless required by applicable law or agreed to in writing, software
 * distributed under the License is distributed on an "AS IS" BASIS,
 * WITHOUT WARRANTIES OR CONDITIONS OF ANY KIND, either express or implied.
 * See the License for the specific language governing permissions and
 * limitations under the License.
 */

package opennlp.tools.tokenize;

import java.util.ArrayList;
import java.util.List;

import opennlp.tools.util.ParamChecks;
import opennlp.tools.util.Span;
import opennlp.tools.util.StringUtil;
import opennlp.tools.util.normalizer.CodePointSet;
import opennlp.tools.util.normalizer.UnicodeDash;

/**
 * A rule-based {@link Tokenizer} which applies Penn Treebank tokenization
 * conventions to English text.
 * <p>
 * The tokenizer is deterministic and needs no trained model. It splits input on
 * whitespace (according to the active {@link opennlp.tools.util.WhitespaceMode})
 * and then splits each whitespace-delimited token using the following rules:
 * <ul>
 *   <li>Leading, trailing, and internal punctuation (including ASCII and Unicode
 *       quotes, brackets, slashes, colons, semicolons, ellipsis, and non-hyphen
 *       dashes) are split off as separate tokens. Multi-character runs of dots
 *       ({@code ...}), hyphens ({@code --}), double backticks ({@code ``}), and
 *       double apostrophes ({@code ''}) are kept together as single tokens.</li>
 *   <li>Commas between digits ({@code 3,000}) and single periods inside words or
 *       numbers ({@code 3.14}, {@code U.S.A.}) stay attached. Single hyphens inside
 *       words ({@code co-worker}) stay attached.</li>
 *   <li>Only a sentence-final period (immediately preceding optional closing
 *       quotes or brackets at the end of the input) is split off; mid-sentence
 *       abbreviation periods such as {@code Mr.} stay attached.</li>
 *   <li>Verb contractions and the Anglo-Saxon genitive ({@code n't}, {@code 'll},
 *       {@code 're}, {@code 've}, {@code 'd}, {@code 'm}, {@code 's}) are split
 *       case-insensitively for both ASCII ({@code '}) and curly ({@code U+2019})
 *       apostrophes while preserving original casing.</li>
 *   <li>Classic Penn Treebank word splits are applied case-insensitively:
 *       {@code cannot} ({@code can not}), {@code gonna} ({@code gon na}),
 *       {@code gotta} ({@code got ta}), {@code wanna} ({@code wan na}),
 *       {@code lemme} ({@code lem me}), {@code gimme} ({@code gim me}),
 *       {@code 'tis} ({@code 't is}), and {@code 'twas} ({@code 't was}).</li>
 *   <li>Quotation marks ({@code "}) are kept as-is rather than rewritten to
 *       {@code ``} or {@code ''} because {@link #tokenizePos(String)} returns
 *       character spans into the original input string.</li>
 * </ul>
 * <p>
 * To obtain a shared instance use {@link #INSTANCE}. An instance is safe to share
 * across threads only when not reconfigured via {@link #setKeepNewLines(boolean)};
 * use {@link #newInstance(boolean)} for an independent instance with a non-default
 * line-break setting.
 *
 * @since 3.1.0
 */
public class TokenizerPTB extends AbstractTokenizer {

  private static final char ASCII_APOSTROPHE = '\'';
  private static final char CURLY_APOSTROPHE = '\u2019';
  private static final char ASCII_HYPHEN = '-';
  private static final char ASCII_PERIOD = '.';
  private static final char ASCII_COMMA = ',';
  private static final char ASCII_BACKTICK = '`';

  /**
   * Single-quote and apostrophe code points matching {@code QuoteCharSequenceNormalizer}
   * plus ASCII apostrophe.
   */
  private static final CodePointSet SINGLE_QUOTES = CodePointSet.of(
      '\'',
      0x2018,  // left single quotation mark
      0x2019,  // right single quotation mark
      0x201A,  // single low-9 quotation mark
      0x201B,  // single high-reversed-9 quotation mark
      0x2039,  // single left-pointing angle quotation mark
      0x203A,  // single right-pointing angle quotation mark
      0x02BC,  // modifier letter apostrophe
      0xFF07   // fullwidth apostrophe
  );

  /**
   * Double-quote code points matching {@code QuoteCharSequenceNormalizer}
   * plus ASCII quotation mark.
   */
  private static final CodePointSet DOUBLE_QUOTES = CodePointSet.of(
      '"',
      0x201C,  // left double quotation mark
      0x201D,  // right double quotation mark
      0x201E,  // double low-9 quotation mark
      0x201F,  // double high-reversed-9 quotation mark
      0x00AB,  // left-pointing double angle quotation mark
      0x00BB,  // right-pointing double angle quotation mark
      0x301D,  // reversed double prime quotation mark
      0x301E,  // double prime quotation mark
      0x301F,  // low double prime quotation mark
      0xFF02   // fullwidth quotation mark
  );

  /**
   * Ellipsis and leader code points matching {@code EllipsisCharSequenceNormalizer}.
   */
  private static final CodePointSet ELLIPSIS_CODE_POINTS = CodePointSet.of(
      0x2025,  // two dot leader
      0x2026   // horizontal ellipsis
  );

  /**
   * Hyphen code points that stay attached when occurring singly inside a word
   * (for example {@code co-worker}).
   */
  private static final CodePointSet WORD_JOINER_HYPHENS = CodePointSet.of(
      UnicodeDash.HYPHEN_MINUS,
      0x2010,  // hyphen
      0x2011   // non-breaking hyphen
  );

  /**
   * Closing punctuation that may follow a sentence-final period at the end of a sentence.
   */
  private static final CodePointSet CLOSING_SENTENCE_PUNCT = SINGLE_QUOTES
      .union(DOUBLE_QUOTES)
      .union(CodePointSet.of(')', ']', '}', '>'));

  /**
   * Punctuation always split off whether at an edge or inside a word.
   */
  private static final CodePointSet ALWAYS_SPLIT_PUNCT = DOUBLE_QUOTES
      .union(ELLIPSIS_CODE_POINTS)
      .union(CodePointSet.of(
          '!', '?', ':', ';',
          '(', ')', '[', ']', '{', '}', '<', '>',
          '`', '@', '#', '$', '%', '^', '&', '*', '+', '=', '~', '|', '\\', '/',
          0x00A1,  // inverted exclamation mark
          0x00BF   // inverted question mark
      ));

  /**
   * Contraction suffixes split off the end of a word, longest match first.
   * The apostrophe matches both ASCII {@code '} and Unicode {@code U+2019}.
   */
  private static final String[] CONTRACTION_SUFFIXES = {
      "n't", "'ll", "'re", "'ve", "'d", "'m", "'s"
  };

  /**
   * Whole-word Penn Treebank splits (word, splitIndex), matched case-insensitively.
   */
  private static final String[] WORD_SPLITS = {
      "cannot", "gonna", "gotta", "wanna", "lemme", "gimme"
  };
  private static final int[] WORD_SPLIT_OFFSETS = {
      3, 3, 3, 3, 3, 3
  };

  /**
   * Leading-apostrophe Penn Treebank splits ({@code 'tis}, {@code 'twas}).
   */
  private static final String[] APOSTROPHE_WORD_SPLITS = {
      "'tis", "'twas"
  };

  /**
   * Use this static reference to retrieve an instance of the
   * {@link TokenizerPTB}.
   * <p>
   * This instance is shared by every caller in the process and must not be reconfigured.
   * Use {@link #newInstance(boolean)} for a tokenizer with a different
   * {@link #setKeepNewLines(boolean)} setting.
   */
  public static final TokenizerPTB INSTANCE = new TokenizerPTB();

  private TokenizerPTB() {
  }

  /**
   * Creates a tokenizer with its own line-break setting, independent of {@link #INSTANCE}.
   * <p>
   * When {@code keepNewLines} is {@code true}, the tokenizer retains all seven Unicode
   * line breaks under {@link opennlp.tools.util.WhitespaceMode#UNICODE}, or only CR/LF
   * under {@link opennlp.tools.util.WhitespaceMode#LEGACY}, as defined by
   * {@link StringUtil#isLineBreak(char)}.
   *
   * @param keepNewLines {@code true} if line separators are returned as tokens.
   * @return A new {@link TokenizerPTB} with that setting.
   * @since 3.1.0
   */
  public static TokenizerPTB newInstance(boolean keepNewLines) {
    TokenizerPTB tokenizer = new TokenizerPTB();
    tokenizer.setKeepNewLines(keepNewLines);
    return tokenizer;
  }

  /**
   * {@inheritDoc}
   *
   * @throws IllegalArgumentException Thrown if {@code s} is {@code null}.
   */
  @Override
  public Span[] tokenizePos(String s) {
    ParamChecks.requireNonNullArg(s, "s");

    int length = s.length();
    if (length == 0) {
      return new Span[0];
    }

    int lastNonWsEnd = findLastNonWhitespaceEnd(s, length);
    List<Span> tokens = new ArrayList<>();
    int i = 0;
    while (i < length) {
      int cp = s.codePointAt(i);
      int cc = Character.charCount(cp);
      if (StringUtil.isWhitespace(cp)) {
        if (keepNewLines && cc == 1 && StringUtil.isLineBreak((char) cp)) {
          tokens.add(new Span(i, i + 1));
        }
        i += cc;
        continue;
      }
      int wordStart = i;
      i += cc;
      while (i < length) {
        int nextCp = s.codePointAt(i);
        if (StringUtil.isWhitespace(nextCp)) {
          break;
        }
        i += Character.charCount(nextCp);
      }
      int wordEnd = i;
      splitWord(s, wordStart, wordEnd, wordEnd == lastNonWsEnd, tokens);
    }
    return tokens.toArray(new Span[0]);
  }

  private static int findLastNonWhitespaceEnd(String s, int length) {
    int pos = length;
    while (pos > 0) {
      int cp = s.codePointBefore(pos);
      if (!StringUtil.isWhitespace(cp)) {
        return pos;
      }
      pos -= Character.charCount(cp);
    }
    return 0;
  }

  /**
   * Splits a single whitespace-delimited word {@code s[wordStart..wordEnd)} into
   * Penn Treebank tokens and appends their spans directly to {@code tokens}.
   */
  private static void splitWord(
      String s, int wordStart, int wordEnd, boolean sentenceFinal, List<Span> tokens) {

    // 1. Find where trailing punctuation begins by scanning backward from wordEnd.
    int coreEnd = findCoreEnd(s, wordStart, wordEnd, sentenceFinal);

    // 2. Emit leading punctuation from wordStart up to coreStart.
    int coreStart = emitLeadingPunctuation(s, wordStart, coreEnd, tokens);

    // 3. Split internal punctuation and contractions inside [coreStart, coreEnd).
    if (coreStart < coreEnd) {
      splitCore(s, coreStart, coreEnd, tokens);
    }

    // 4. Emit trailing punctuation directly from [coreEnd, wordEnd) in forward order.
    if (coreEnd < wordEnd) {
      emitPunctuationRange(s, coreEnd, wordEnd, tokens);
    }
  }

  /**
   * Scans backward from {@code wordEnd} over trailing punctuation and returns the
   * exclusive end offset of the word core.
   */
  private static int findCoreEnd(String s, int wordStart, int wordEnd, boolean sentenceFinal) {
    int end = wordEnd;
    boolean onlyClosingAfter = true;

    while (end > wordStart) {
      int cp = s.codePointBefore(end);
      int cc = Character.charCount(cp);

      if (cp == ASCII_PERIOD) {
        int runStart = end - 1;
        while (runStart > wordStart && s.charAt(runStart - 1) == ASCII_PERIOD) {
          runStart--;
        }
        int runLen = end - runStart;
        if (runLen >= 2) {
          // Ellipsis run (.. or ...) is always split off as trailing punctuation.
          end = runStart;
          onlyClosingAfter = false;
          continue;
        }
        // Single period: split only when sentence-final (possibly before closing quotes/brackets).
        if (sentenceFinal && onlyClosingAfter && runStart > wordStart) {
          end = runStart;
          onlyClosingAfter = false;
          continue;
        }
        break;
      }

      if (isTrailingEdgePunctuation(cp)) {
        if (!CLOSING_SENTENCE_PUNCT.contains(cp)) {
          onlyClosingAfter = false;
        }
        end -= cc;
        continue;
      }

      break;
    }

    return end;
  }

  /**
   * Emits leading punctuation tokens starting at {@code wordStart} and returns the
   * start offset of the remaining core.
   */
  private static int emitLeadingPunctuation(
      String s, int wordStart, int coreEnd, List<Span> tokens) {
    int pos = wordStart;
    while (pos < coreEnd) {
      int cp = s.codePointAt(pos);
      int cc = Character.charCount(cp);

      // Keep leading apostrophe attached for 'tis and 'twas.
      if (isApostrophe(cp) && matchesApostropheWordSplit(s, pos, coreEnd)) {
        break;
      }

      // Multi-dot ellipsis run (.. or ...).
      if (cp == ASCII_PERIOD) {
        int runEnd = scanAsciiRun(s, pos, coreEnd, ASCII_PERIOD);
        if (runEnd - pos >= 2) {
          tokens.add(new Span(pos, runEnd));
          pos = runEnd;
          continue;
        }
        // Leading single period before non-digit (e.g. ".foo" -> ".", "foo"),
        // but keep decimal numbers like ".5" intact.
        if (pos + 1 < coreEnd && Character.isDigit(s.codePointAt(pos + 1))) {
          break;
        }
        tokens.add(new Span(pos, pos + 1));
        pos++;
        continue;
      }

      // Multi-hyphen run (-- or ---) kept as one token.
      if (cp == ASCII_HYPHEN) {
        int runEnd = scanAsciiRun(s, pos, coreEnd, ASCII_HYPHEN);
        tokens.add(new Span(pos, runEnd));
        pos = runEnd;
        continue;
      }

      // Double backtick (``) or double apostrophe ('') kept as one token,
      // unless the second apostrophe starts 'tis or 'twas.
      if ((cp == ASCII_BACKTICK || cp == ASCII_APOSTROPHE)
          && pos + 1 < coreEnd && s.charAt(pos + 1) == cp
          && !(cp == ASCII_APOSTROPHE && matchesApostropheWordSplit(s, pos + 1, coreEnd))) {
        tokens.add(new Span(pos, pos + 2));
        pos += 2;
        continue;
      }

      if (isLeadingEdgePunctuation(cp)) {
        tokens.add(new Span(pos, pos + cc));
        pos += cc;
        continue;
      }

      break;
    }
    return pos;
  }

  /**
   * Emits punctuation tokens covering {@code [start, end)} in forward order,
   * grouping multi-character tokens ({@code ...}, {@code --}, {@code ''}, {@code ``}).
   */
  private static void emitPunctuationRange(String s, int start, int end, List<Span> tokens) {
    int pos = start;
    while (pos < end) {
      int cp = s.codePointAt(pos);
      int cc = Character.charCount(cp);
      if (cp == ASCII_PERIOD) {
        int runEnd = scanAsciiRun(s, pos, end, ASCII_PERIOD);
        tokens.add(new Span(pos, runEnd));
        pos = runEnd;
      } else if (cp == ASCII_HYPHEN) {
        int runEnd = scanAsciiRun(s, pos, end, ASCII_HYPHEN);
        tokens.add(new Span(pos, runEnd));
        pos = runEnd;
      } else if ((cp == ASCII_APOSTROPHE || cp == ASCII_BACKTICK)
          && pos + 1 < end && s.charAt(pos + 1) == cp) {
        tokens.add(new Span(pos, pos + 2));
        pos += 2;
      } else {
        tokens.add(new Span(pos, pos + cc));
        pos += cc;
      }
    }
  }

  /**
   * Splits internal punctuation inside {@code [start, end)} and delegates each
   * non-punctuation segment to {@link #splitSegment}.
   */
  private static void splitCore(String s, int start, int end, List<Span> tokens) {
    int segStart = start;
    int pos = start;
    while (pos < end) {
      int cp = s.codePointAt(pos);
      int cc = Character.charCount(cp);
      int punctEnd = internalPunctuationEnd(s, pos, start, end, cp, cc);
      if (punctEnd > pos) {
        if (segStart < pos) {
          splitSegment(s, segStart, pos, tokens);
        }
        tokens.add(new Span(pos, punctEnd));
        pos = punctEnd;
        segStart = pos;
      } else {
        pos += cc;
      }
    }
    if (segStart < end) {
      splitSegment(s, segStart, end, tokens);
    }
  }

  /**
   * If an internal punctuation token starts at {@code pos}, returns its exclusive
   * end offset; otherwise returns {@code pos}.
   */
  private static int internalPunctuationEnd(
      String s, int pos, int coreStart, int coreEnd, int cp, int cc) {

    // Multi-dot ellipsis run (.. or ...).
    if (cp == ASCII_PERIOD) {
      int runEnd = scanAsciiRun(s, pos, coreEnd, ASCII_PERIOD);
      return (runEnd - pos >= 2) ? runEnd : pos;
    }

    // Multi-hyphen run (--) or non-hyphen Unicode dash (en-dash, em-dash, etc.).
    if (cp == ASCII_HYPHEN) {
      int runEnd = scanAsciiRun(s, pos, coreEnd, ASCII_HYPHEN);
      return (runEnd - pos >= 2) ? runEnd : pos;
    }
    if (UnicodeDash.isDash(cp) && !WORD_JOINER_HYPHENS.contains(cp)) {
      return pos + cc;
    }

    // Comma: kept only when directly between two digits (e.g. 3,000).
    if (cp == ASCII_COMMA) {
      boolean betweenDigits = pos > coreStart
          && pos + 1 < coreEnd
          && Character.isDigit(s.codePointBefore(pos))
          && Character.isDigit(s.codePointAt(pos + 1));
      return betweenDigits ? pos : pos + 1;
    }

    // Double backtick (``).
    if (cp == ASCII_BACKTICK && pos + 1 < coreEnd && s.charAt(pos + 1) == ASCII_BACKTICK) {
      return pos + 2;
    }

    // Always-split punctuation (including Unicode quotes, ellipsis, brackets, slashes, etc.).
    if (ALWAYS_SPLIT_PUNCT.contains(cp)) {
      return pos + cc;
    }

    return pos;
  }

  /**
   * Splits a core word segment (no internal split punctuation) by stripping any
   * remaining edge single quotes/hyphens and applying Penn Treebank word and
   * contraction splits.
   */
  private static void splitSegment(String s, int start, int end, List<Span> tokens) {
    // Strip any edge punctuation exposed by internal splits (for example "foo,'don't'").
    int segEnd = end;
    while (segEnd > start) {
      int cp = s.codePointBefore(segEnd);
      int cc = Character.charCount(cp);
      if (SINGLE_QUOTES.contains(cp) || UnicodeDash.isDash(cp)) {
        segEnd -= cc;
      } else {
        break;
      }
    }

    int segStart = start;
    while (segStart < segEnd) {
      int cp = s.codePointAt(segStart);
      int cc = Character.charCount(cp);
      if (isApostrophe(cp) && matchesApostropheWordSplit(s, segStart, segEnd)) {
        break;
      }
      if (SINGLE_QUOTES.contains(cp) || UnicodeDash.isDash(cp)) {
        tokens.add(new Span(segStart, segStart + cc));
        segStart += cc;
      } else {
        break;
      }
    }

    if (segStart < segEnd) {
      splitWordCore(s, segStart, segEnd, tokens);
    }

    if (segEnd < end) {
      emitPunctuationRange(s, segEnd, end, tokens);
    }
  }

  /**
   * Applies Penn Treebank whole-word splits and contraction suffix splits to
   * {@code s[start..end)} and appends spans to {@code tokens}.
   */
  private static void splitWordCore(String s, int start, int end, List<Span> tokens) {
    int length = end - start;

    // Leading-apostrophe splits: 'tis -> 't is, 'twas -> 't was.
    if (matchesApostropheWordSplit(s, start, end)) {
      tokens.add(new Span(start, start + 2));
      tokens.add(new Span(start + 2, end));
      return;
    }

    // Classic whole-word splits: cannot, gonna, gotta, wanna, lemme, gimme.
    for (int k = 0; k < WORD_SPLITS.length; k++) {
      String word = WORD_SPLITS[k];
      if (length == word.length() && s.regionMatches(true, start, word, 0, length)) {
        int splitAt = start + WORD_SPLIT_OFFSETS[k];
        tokens.add(new Span(start, splitAt));
        tokens.add(new Span(splitAt, end));
        return;
      }
    }

    // Contraction suffixes (ASCII ' or Unicode curly apostrophe U+2019).
    for (String suffix : CONTRACTION_SUFFIXES) {
      int suffixLength = suffix.length();
      if (length > suffixLength && matchesContractionSuffix(s, end - suffixLength, suffix)) {
        tokens.add(new Span(start, end - suffixLength));
        tokens.add(new Span(end - suffixLength, end));
        return;
      }
    }

    tokens.add(new Span(start, end));
  }

  private static boolean matchesApostropheWordSplit(String s, int start, int end) {
    int length = end - start;
    if (length < 4 || !isApostrophe(s.charAt(start))) {
      return false;
    }
    for (String target : APOSTROPHE_WORD_SPLITS) {
      if (length == target.length()
          && s.regionMatches(true, start + 1, target, 1, length - 1)) {
        return true;
      }
    }
    return false;
  }

  private static boolean matchesContractionSuffix(String s, int offset, String suffix) {
    int suffixLength = suffix.length();
    if (offset < 0 || offset + suffixLength > s.length()) {
      return false;
    }
    for (int i = 0; i < suffixLength; i++) {
      char expected = suffix.charAt(i);
      char actual = s.charAt(offset + i);
      if (expected == ASCII_APOSTROPHE) {
        if (!isApostrophe(actual)) {
          return false;
        }
      } else if ((actual | 0x20) != expected) {
        return false;
      }
    }
    return true;
  }

  private static int scanAsciiRun(String s, int start, int end, char target) {
    int pos = start;
    while (pos < end && s.charAt(pos) == target) {
      pos++;
    }
    return pos;
  }

  private static boolean isApostrophe(int cp) {
    return cp == ASCII_APOSTROPHE || cp == CURLY_APOSTROPHE;
  }

  private static boolean isLeadingEdgePunctuation(int cp) {
    return cp == ASCII_COMMA
        || SINGLE_QUOTES.contains(cp)
        || ALWAYS_SPLIT_PUNCT.contains(cp)
        || UnicodeDash.isDash(cp);
  }

  private static boolean isTrailingEdgePunctuation(int cp) {
    return cp == ASCII_COMMA
        || SINGLE_QUOTES.contains(cp)
        || ALWAYS_SPLIT_PUNCT.contains(cp)
        || UnicodeDash.isDash(cp);
  }
}
