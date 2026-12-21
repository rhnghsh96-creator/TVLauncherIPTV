# Starts the fast Home helper. Lives on the stick at /data/local/tmp/fast-home.sh.
# Run from any ADB app or computer on the same Wi-Fi:  sh /data/local/tmp/fast-home.sh
pkill -f '[t]vhome_hom[e]'
sleep 1
ps | grep ' logcat$' | while read u pid ppid rest; do [ "$u" = shell ] && [ "$ppid" = 1 ] && kill $pid; done
APK=$(pm path com.gathin.tvhome | cut -d: -f2)
CLASSPATH=$APK nohup app_process /system/bin --nice-name=tvhome_home com.gathin.tvhome.ShellMain $APK >/dev/null 2>&1 &
sleep 2
echo "helpers running: $(ps | grep -c '[t]vhome_home')"
