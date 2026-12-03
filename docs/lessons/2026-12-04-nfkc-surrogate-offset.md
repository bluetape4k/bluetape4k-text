# NFKC 보조 평면 offset 매핑

## 맥락

Issue [#357](https://github.com/bluetape4k/bluetape4k-text/issues/357)은
`AhoCorasickAutomaton`의 `NormalizationForm.NFKC` 경로에서 보조 평면 호환
문자의 공개 match offset이 low surrogate만 가리키는 문제를 다룬다.

`X𝔸Y`에서 `𝔸`(U+1D538)는 NFKC로 `A`가 된다. 기존 구현은 정규화 segment를
UTF-16 code unit별로 누적했기 때문에 high surrogate를 먼저 독립 문자로
정규화한 뒤 low surrogate를 마지막 기여 위치로 기록했다. 그 결과
`parseText`가 원본 범위 `[2..2]`를 반환했고, `substring`, `tokenize`,
`replaceAll`이 유효하지 않은 surrogate 절반을 소비할 수 있었다.

## 결정

`OffsetMapping.appendSegment`의 prefix 누적 단위를 Unicode code point로
변경한다. 한 code point에 속한 UTF-16 code unit은 동일한 정규화 prefix
경계를 공유하고, 정규화 결과의 end sentinel은 원본 code point의 exclusive
끝을 유지한다. 기존 NFC 자모 합성, NFKC 확장, combining mark 및 segment
길이 제한 규칙은 그대로 둔다.

새로운 dependency나 public API 변경은 추가하지 않는다.

## 결과와 검증

- RED: 보조 평면 NFKC 회귀 테스트가 실제 `start=2`와 기대 `start=1`의
  불일치로 실패했다.
- GREEN: `parseText`가 `[1..2]`를 반환하고 원본 code point를 복원한다.
- `tokenize`가 전체 code point를 match token으로 보존한다.
- `replaceAll`이 `X[LETTER_A]Y`를 반환한다.
- `./gradlew test`: 683 tests, 0 failures, 0 errors, 0 skipped.
- `./gradlew detekt` 및 `./gradlew build -x test`: 성공.

## 재발 방지

정규화 또는 case-folding offset 매핑을 변경할 때는 code point가 두 개
이상의 UTF-16 unit을 차지하거나 정규화로 길이가 줄어드는 입력을 함께
검증한다. 최소 회귀 집합은 public `parseText`, `tokenize`, `replaceAll`의
결과와 원본 `substring` 경계다.
