# Room, WorkManager는 자체 consumer 규칙으로 충분해요. ML Kit은 R8 전체 모드(AGP 기본값)에서 아래 보완이 필요해요.
# WorkManager 워커 클래스는 리플렉션으로 생성되므로 이름과 생성자를 유지해요.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }

# ML Kit 초기화(firebase-components ComponentDiscovery)는 매니페스트에 적힌 등록 클래스를
# 리플렉션으로 인자 없이 생성해요. firebase-components 16.1.0의 consumer 규칙
# (-keep class * implements ComponentRegistrar)은 멤버를 지정하지 않아서, R8 전체 모드에서는
# 생성자가 지워져 NoSuchMethodException → TextRecognizer 생성 실패 → 모든 사진이 FAILED가 됐어요(Checker#2 P0-1).
# 대상: CommonComponentRegistrar, VisionCommonRegistrar, TextRegistrar
-keep class * implements com.google.firebase.components.ComponentRegistrar { <init>(); }
