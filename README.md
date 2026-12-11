# TwinWall

앨범의 사진을 주기적으로 바꿔 보여 주는 Android 라이브 배경화면 앱입니다.
폴더블 기기에서는 **외부 화면과 내부 화면에 서로 다른 앨범**을 지정할 수 있습니다. (바 타입 스마트폰에서의 동작은 미확인)

- 앱 이름: TwinWall
- 패키지명: `com.digino.twinwallpaperchanger`
- 버전: 1.1.1

## 주요 기능

- **화면별 앨범**: 외부/내부 화면에 각자의 앨범을 지정. 접고 펴면 바로 반영
- **주기 전환**: 숫자 + 단위(초/분/시간/일)로 화면별 주기 지정
  - 화면이 꺼져 있거나 쓰지 않는 쪽 화면이어도 시간이 흐르고, 주기가 되면 멈췄다가 그 화면이 보일 때 바뀜(설정 "화면이 꺼져 있을 때 타이머 정지"로 멈추게 할 수 있음)
  - 다른 앱을 쓰는 중에 주기가 되면 홈 화면으로 돌아올 때 바뀜
- **홈 화면 제스처**: 빈 곳 더블탭/트리플탭으로 다음·이전 사진(동작 지정 가능)
- **자동 전환**: 홈 화면이 표시될 때 / 잠금 해제 시 다음 사진(ON/OFF)
- **표시 범위(크롭)**: 화면 비율 박스에 맞춰 확대·축소·이동. 같은 화면 종류의 앨범끼리 공유, 앨범에서 지운 뒤 다시 추가해도 유지
- **앨범 관리**: 사진 추가(Photo Picker), 정렬(이름·촬영일·추가일)과 실행 취소, 드래그로 사진·앨범 순서 변경, 선택한 사진 한꺼번에 삭제, 다른 앨범으로 보내기(복사, 외부↔내부 가능, 새 앨범으로도)
- **이미지 뷰어**: 좌우 넘기기, 폴더·파일명·해상도·용량 표시, 배경으로 설정/크롭/삭제

## 요구 사항

- Android 12(API 31) 이상
- 사진 접근 권한 "모두 허용"(원본 파일명과 폴더를 읽고, 원본을 복사하지 않고 직접 참조)
- 검증 기기: Galaxy fold 8 Ultra(SM-F976Q), Android 17 / One UI 9.0

## 처음 사용하기

1. 앨범 탭(외부/내부)에서 **+**로 앨범을 만들고 사진을 추가한 뒤 **시작**을 누릅니다.
2. 배경이 적용되지 않은 화면에서 **시작**을 누르면 적용 화면이 바로 열립니다(상단 배너의 **적용하기**로도 열 수 있습니다). "홈 화면 및 잠금화면"을 고릅니다.
3. 폴더블 기기는 외부/내부 화면의 배경이 따로 저장됩니다. **접은 상태에서 한 번, 편 상태에서 한 번** 적용합니다.

> 앱을 강제 종료하면 시스템이 배경을 기본값으로 되돌립니다. 그때는 다시 적용하세요.
> One UI의 "두 번 눌러 화면 끄기"나 홈 앱의 두 번 탭 기능이 켜져 있으면 더블탭 제스처와 겹칩니다.

## 빌드

필요 환경: JDK 21, Android SDK(platform 37.2, build-tools 37.0.0). Gradle은 wrapper(9.9.3)를 씁니다.

```bash
export JAVA_HOME=<JDK 21 경로>
export ANDROID_HOME=<Android SDK 경로>

./gradlew :app:assembleRelease   # 배포용(R8 축소)  → app/build/outputs/apk/release/app-release.apk
./gradlew :app:assembleDebug     # 개발용          → app/build/outputs/apk/debug/app-debug.apk
./gradlew :app:testDebugUnitTest # 단위·Robolectric 테스트
```

설치:

```bash
adb install --user 0 -r app/build/outputs/apk/release/app-release.apk
```

- 릴리스 빌드는 개인용으로 **디버그 키로 서명**합니다. Play 스토어 배포에는 별도의 서명 키가 필요합니다.
- 듀얼 메신저 등 다른 사용자 프로필이 있는 기기에서는 `--user 0`을 붙여야 중복 설치되지 않습니다.

## 기술 구성

Kotlin, Jetpack Compose(Material 3), Room, DataStore, Coil 3, Navigation Compose, AGP 9.5(내장 Kotlin 2.5), 수동 DI.

```
app/src/main/java/com/digino/twinwallpaperchanger/
├─ data/        DB(Room), MediaStore 접근, 설정(DataStore), 저장소
├─ domain/      순수 로직: 크롭 계산, 재생 규칙, 주기 판정, 탭 감지, 트리거 중복 방지
├─ wallpaper/   라이브 배경화면 서비스·엔진, 주기 타이머, 디코드·캐시, 그리기
└─ ui/          앨범 목록·상세, 이미지 뷰어, 크롭 편집, 설정, 도움말
```

- 배경은 `WallpaperService`(라이브 배경화면)로 직접 그립니다. 홈 화면 제스처와 화면별 이미지를 위해서입니다.
- One UI는 접거나 펼 때마다 엔진을 새로 만들기 때문에, 캐시와 타이머는 서비스 수준에서 관리합니다.
