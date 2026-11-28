# ML Kit, Room, WorkManager는 자체 consumer 규칙을 포함하고 있어 추가 규칙이 거의 필요 없어요.
# WorkManager 워커 클래스는 리플렉션으로 생성되므로 이름을 유지해요.
-keep class * extends androidx.work.ListenableWorker { <init>(...); }
