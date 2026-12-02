# The Shizuku user service is started by class name in a separate (shell) process, and Shizuku
# picks its constructor by reflection, so neither may be renamed or removed.
-keep class io.github.joroizin.callrecorder.shell.ShellCaptureService {
    public <init>(...);
}
