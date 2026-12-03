# The native library uses these class and constructor names through JNI.
-keep class com.google.mediapipe.tasks.decision.DecisionMaker {
    native <methods>;
}
-keep class com.google.mediapipe.tasks.decision.BooleanResult {
    <init>(boolean, float, float);
}
-keep class com.google.mediapipe.tasks.decision.ChoiceResult {
    <init>(java.lang.String, java.lang.String[], float[], float);
}
-keep class com.google.mediapipe.tasks.decision.ScoreResult {
    <init>(java.lang.String, float, float[], float);
}
