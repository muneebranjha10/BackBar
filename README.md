# HypeMotion V3
Created by s23_hype. Standalone experimental LSPosed module for Samsung One UI Home 18.0.07.53. Use a modern LSPosed implementation supporting the libxposed module and remote preference APIs (minimum module API 101, target 102).

Enable the module for One UI Home only, restart Home or reboot, open HypeMotion and switch on App transitions. Launch from a normal icon on the portrait home screen and swipe back. The in-app demo is available without root and does not indicate hook status. The selected scope is reported separately. Filter logcat for HypeMotion to see launcher method attachment and first use of each transition path.

The adapter modifies the geometry supplied to Samsung's existing crop and surface transaction code. The launcher owns the real task, gesture recognition, live target, cancellation, navigation and finish timing. The V3 clock starts on icon release or swipe release. The cinematic slow replay is not applied on device. Blur uses a transient hardware effect on the floating icon layer and Samsung's available background treatment. There is no screen capture, task image history or permission request. The optional zoom changes the high-end Samsung profile for launcher transitions, which can affect other animations using that profile. Home Up tuning can override some settings.

Geometry falls back on unsupported inputs, including widgets, landscape, multiple targets and keyguard launches. No Samsung APK, screenshot or private signing material is included. This is a test build, signed with a CI test key. Disable HypeMotion in LSPosed and restart Home to fully revert. Keep the module disabled if a different launcher version causes problems.

Build with JDK 25 and the Android SDK using bash gradlew :app:testDebugUnitTest :app:assemblePreview. GPL-3.0.
