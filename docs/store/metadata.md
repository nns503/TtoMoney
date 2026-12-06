# 스토어 등록 문구 초안

## 한국어 공통

- 앱 이름 **또머니**
- 보조 제목 **가볍게 쓰는 개인 가계부**
- 짧은 설명 **수입·지출과 영수증을 한곳에. 달력과 기간별 합계를 로그인 없이 확인하세요.**
- 긴 설명

  또머니에 오늘의 수입과 지출을 기록해 보세요. 날짜와 금액을 입력하고 분류를 선택해요. 기억할 내용은 메모로 남기고 영수증은 사진으로 첨부할 수 있어요.

  일간·주간·월간·연간 합계와 달력으로 기록을 확인하세요. 결제 문구를 붙여넣으면 날짜·금액·가맹점이 입력되고, 저장 전에 값을 수정할 수 있어요.

  앱은 계정 없이 바로 시작할 수 있어요. 가계부와 사진을 기기에 저장하며 라이트·다크 화면을 제공해요.

- iOS 검색 키워드 초안 **가계부,수입,지출,영수증,장부,생활비,결제,달력**
- 지원/개인정보 링크용 원본 [지원 및 개인정보 페이지 원본](site/index.html). 스토어 등록용으로 [지원 URL](https://nns503.github.io/TtoMoney/#support)과 [개인정보 URL](https://nns503.github.io/TtoMoney/#privacy)을 준비한다.
- 카테고리 초안 **금융 / Finance**. 키워드와 카테고리는 콘솔 선택지와 사용자 결정으로 확정한다.

## Google Play 심사 안내 초안

로그인이 필요 없습니다. 앱을 열어 오른쪽 아래 추가 버튼을 누른 뒤 지출을 입력하고 저장하면 기간별 내역과 합계를 확인할 수 있습니다. 결제 자동 등록은 선택 기능입니다. 설정에서 안내를 읽고 동의한 후 Android 알림 접근을 허용하고 대상 앱을 선택합니다. 서비스는 사용자가 선택한 앱의 결제 알림에서 거래 필드를 추출하며 알림 원문을 기록하거나 전송하지 않습니다. 특정 금융앱 계정 없이 **설정 → 자동 입력 설정 → 알림 처리 미리보기**에 아래 예시를 입력해 추출을 확인할 수 있습니다.

## App Store 심사 안내 초안

No sign-in or account is needed. Tap the plus button to add an expense. You can add a note and use the system photo picker to attach a receipt. The Shortcuts action “결제 가져오기” accepts text selected or supplied by the user. Automatic recording is optional and disabled by default. Reviewers can verify parsing without a bank account under Settings → Automatic Input → Notification Preview, or paste a sample into the new entry view. The app stores transactions and receipts locally.

### 재현용 합성 문구

```text
카드 승인 12,300원 · 누적 45,000원
2026/12/05
가맹점: 테스트 카페
```
