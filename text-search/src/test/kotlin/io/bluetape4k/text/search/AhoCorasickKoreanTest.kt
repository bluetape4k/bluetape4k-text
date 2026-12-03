package io.bluetape4k.text.search

import io.bluetape4k.logging.KLogging
import io.bluetape4k.logging.debug
import io.bluetape4k.assertions.shouldBeEqualTo
import io.bluetape4k.assertions.shouldHaveSize
import io.bluetape4k.assertions.shouldNotBeNull
import org.junit.jupiter.api.Test
import org.junit.jupiter.api.TestInstance

/**
 * 한글(Hangul) 텍스트에 대한 Aho-Corasick 검색 동작 검증.
 *
 * - NFC 정규화로 conjoining 자모 분리(`U+1100~`) 입력에서도 음절(`U+AC00~`) 키워드가 매치되어야 한다.
 * - NFKC 정규화로 합성 기호(`㈜` 등)가 풀어진 형태(`(주)`) 키워드와 매치되어야 한다.
 * - 한글에는 [WordBoundary.LATIN_ALPHA]가 적합하지 않음을 명시적으로 검증한다.
 */
@TestInstance(TestInstance.Lifecycle.PER_CLASS)
class AhoCorasickKoreanTest {

    @Suppress("ConstPropertyName")
    companion object: KLogging() {
        // U+1100 Hangul Choseong Kiyeok + U+1161 Hangul Jungseong A → NFC → U+AC00 "가"
        // 명시적 \uXXXX escape — IDE/source 인코딩이 자모를 자동 합성하지 않도록 보장
        private const val DECOMPOSED_GA = "가"  // 2 chars
        private const val COMPOSED_GA = "가"          // 1 char "가"

        // U+321C PARENTHESIZED HANGUL CIEUC U "㈜" → NFKC → "(주)" (3 chars)
        private const val CIRCLED_JU = "㈜"
    }

    @Test
    fun `NFC 정규화로 자모 분리 텍스트에서 키워드 매치`() {
        // 준비 — 키워드는 음절 형태("가"), 입력은 자모 분리 형태(ᄀ + ᅡ)
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFC
            keyword(COMPOSED_GA, "GA")
        }
        val input = "X" + DECOMPOSED_GA + "Y"  // 4 chars: 'X', ᄀ(U+1100), ᅡ(U+1161), 'Y'
        input.length shouldBeEqualTo 4

        // 실행
        val matches = automaton.parseText(input)

        // 검증 — 1건 매치 발생.
        // OffsetMapping 알고리즘 특성: NFC 합성 시 "마지막 기여 origPos"가 매핑되므로
        // 합성 음절 '가'(norm pos 1)는 종결 자모 ᅡ(origPos=2)로 역매핑된다.
        // 따라서 (start, end) == (2, 2) — 합성에 마지막으로 기여한 단일 char만 가리킴.
        matches shouldHaveSize 1
        val first = matches.first()
        first.value shouldBeEqualTo "GA"
        first.start shouldBeEqualTo 2
        first.end shouldBeEqualTo 2
        log.debug {
            "NFC 자모-분리 매치: $first (참고: 합성 결과 위치는 마지막 기여 origPos에 매핑됨)"
        }
    }

    @Test
    fun `NFC + WHITESPACE_SEPARATED로 한글 단어 경계 매치`() {
        // 준비
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFC
            wordBoundary = WordBoundary.WHITESPACE_SEPARATED
            keyword("사과", "APPLE")
            keyword("바나나", "BANANA")
        }
        val input = "오늘 사과 와 바나나 를 먹었다"

        // 실행
        val matches = automaton.parseText(input)

        // 검증 — 공백으로 분리된 두 토큰만 매치
        matches shouldHaveSize 2
        val byValue = matches.associateBy { it.value }
        val apple = byValue["APPLE"].shouldNotBeNull()
        val banana = byValue["BANANA"].shouldNotBeNull()
        // 각 매치의 substring이 원본과 일치
        input.substring(apple.start, apple.end + 1) shouldBeEqualTo "사과"
        input.substring(banana.start, banana.end + 1) shouldBeEqualTo "바나나"
        log.debug { "공백 경계 한글 매치: $matches" }
    }

    @Test
    fun `NFKC 정규화로 ㈜ 포함 텍스트에서 키워드 매치`() {
        // 준비 — 키워드는 풀어진 형태 "(주)", 입력은 합성 기호 "㈜"
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFKC
            keyword("(주)", "CORP")
        }
        val input = "회사명: " + CIRCLED_JU + "블루테이프"
        // 회(0)사(1)명(2):(3) (4)㈜(5)블(6)루(7)테(8)이(9)프(10)
        val expectedStart = 5

        // 실행
        val matches = automaton.parseText(input)

        // 검증 — 1건 매치, 원본 offset은 ㈜ 위치 (start == end == 5)
        matches shouldHaveSize 1
        val first = matches.first()
        first.value shouldBeEqualTo "CORP"
        first.start shouldBeEqualTo expectedStart
        first.end shouldBeEqualTo expectedStart
        input.substring(first.start, first.end + 1) shouldBeEqualTo CIRCLED_JU
        log.debug { "NFKC ㈜ 매치: $first" }
    }

    @Test
    fun `NFKC 보조 평면 compatibility 문자의 전체 surrogate 범위를 매치`() {
        // 준비 — U+1D538 MATHEMATICAL DOUBLE-STRUCK CAPITAL A(2 UTF-16 units)는 NFKC에서 "A"가 된다.
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFKC
            keyword("A", "LETTER_A")
        }
        val supplementary = "\uD835\uDD38"
        val input = "X$supplementary" + "Y"
        input.length shouldBeEqualTo 4

        // 실행
        val matches = automaton.parseText(input)

        // 검증 — 공개 match offset은 원본 보조 문자의 high/low surrogate 두 단위를 모두 포함해야 한다.
        matches shouldHaveSize 1
        val first = matches.first()
        first.value shouldBeEqualTo "LETTER_A"
        first.start shouldBeEqualTo 1
        first.end shouldBeEqualTo 2
        input.substring(first.start, first.end + 1) shouldBeEqualTo supplementary
        log.debug { "NFKC 보조 평면 매치: $first" }
    }

    @Test
    fun `NFKC 보조 평면 compatibility 문자의 tokenize 결과가 code point를 보존`() {
        // 준비
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFKC
            keyword("A", "LETTER_A")
        }
        val supplementary = "\uD835\uDD38"
        val input = "X$supplementary" + "Y"

        // 실행
        val matches = automaton.tokenize(input).filterIsInstance<SearchToken.Match<String>>()

        // 검증 — Match token은 surrogate 절반이 아니라 원본 code point 전체를 포함해야 한다.
        matches shouldHaveSize 1
        matches.single().text shouldBeEqualTo supplementary
        log.debug { "NFKC 보조 평면 tokenize match: ${matches.single()}" }
    }

    @Test
    fun `NFKC 보조 평면 compatibility 문자의 replaceAll이 code point를 보존`() {
        // 준비
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFKC
            keyword("A", "LETTER_A")
        }
        val supplementary = "\uD835\uDD38"
        val input = "X$supplementary" + "Y"

        // 실행
        val replaced = automaton.replaceAll(input) { "[${it.value}]" }

        // 검증 — 치환 전후에 원본 surrogate pair가 단독으로 남지 않아야 한다.
        replaced shouldBeEqualTo "X[LETTER_A]Y"
        log.debug { "NFKC 보조 평면 replaceAll 결과: $replaced" }
    }

    @Test
    fun `LATIN_ALPHA boundary는 한글에 적합하지 않음 - CJK도 alphabetic이라 경계가 형성되지 않음`() {
        // 준비 — Character.isAlphabetic()은 한글도 true이므로 한글 사이 경계가 인식되지 않음
        // → "사과"가 "사과나무" 같은 합성어 안에 있어도 매치되지 않는다는 점을 보여주는 경고 케이스
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFC
            wordBoundary = WordBoundary.LATIN_ALPHA
            keyword("사과", "APPLE")
        }
        // 합성어 "사과나무" — "사과" 뒤에 한글이 이어지므로 LATIN_ALPHA 경계 미형성 → 매치 실패
        val compounded = "사과나무"

        // 실행
        val matches = automaton.parseText(compounded)

        // 검증 — 한글은 모두 alphabetic이라 경계로 분리되지 않아 매치되지 않음
        matches shouldHaveSize 0
        log.debug { "LATIN_ALPHA 한글 부적합 케이스: matches=$matches (한글에는 WHITESPACE_SEPARATED 권장)" }
    }

    @Test
    fun `한글 텍스트에서 replaceAll 마스킹`() {
        // 준비
        val automaton = ahoCorasick<String> {
            normalization = NormalizationForm.NFC
            keyword("비밀", "***")
            keyword("암호", "***")
        }
        val input = "이것은 비밀 이고 저것은 암호 이다"

        // 실행
        val result = automaton.replaceAll(input) { match -> match.value }

        // 검증
        result shouldBeEqualTo "이것은 *** 이고 저것은 *** 이다"
        log.debug { "한글 마스킹 결과: $result" }
    }
}
