#!/system/bin/sh
# Development-only QCS root-side recorder. Start via adb shell su 0 sh ...
# The unprivileged Android app requests recording through its app-scoped external directory.
SHARED="/sdcard/Android/data/com.fivehome.qcsboard/files/stt"
REQUEST="$SHARED/record.request"
DONE="$SHARED/record.done"
ERROR="$SHARED/record.error"
BUSY="$SHARED/record.busy"
OUTPUT="$SHARED/test48k.wav"
TEMP="/data/local/tmp/fivehome-helper-48k.wav"
LOG="/data/local/tmp/fivehome-recorder.log"

if [ ! -d "$SHARED" ]; then
    echo "ERROR: Missing app stt directory: $SHARED" > "$LOG"
    exit 1
fi

echo "READY: root recorder helper running" > "$LOG"
rm -f "$REQUEST" "$DONE" "$ERROR" "$BUSY"

while true; do
    if [ -f "$REQUEST" ]; then
        rm -f "$REQUEST" "$DONE" "$ERROR" "$BUSY" "$TEMP"
        echo "Recording requested" >> "$LOG"
        echo "recording" > "$BUSY"
        if tinycap "$TEMP" -D 0 -d 0 -c 1 -r 48000 -b 16 -T 5 >> "$LOG" 2>&1; then
            SIZE=0
            if [ -f "$TEMP" ]; then
                SIZE=$(wc -c < "$TEMP")
            fi
            if [ "$SIZE" -gt 100000 ] && cp "$TEMP" "$OUTPUT"; then
                echo "ok" > "$DONE"
                echo "Recording copied ($SIZE bytes)" >> "$LOG"
            else
                echo "Recorded WAV file missing, too short, or copy failed" > "$ERROR"
                echo "ERROR: Recorded WAV unavailable" >> "$LOG"
            fi
        else
            echo "tinycap failed; check /data/local/tmp/fivehome-recorder.log" > "$ERROR"
            echo "ERROR: tinycap failed" >> "$LOG"
        fi
        rm -f "$BUSY"
    fi
    sleep 1
done
