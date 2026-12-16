set -e
T=/home/claude/tools/minapk/package/tools
AAPT2=/home/claude/tools/bin/aapt2_64
B=/home/claude/build/apk
rm -rf $B && mkdir -p $B/res $B/gen $B/classes $B/dex
$AAPT2 compile --dir app/res -o $B/res.zip
$AAPT2 link -o $B/base.apk -I /home/claude/tools/android-30.jar --manifest app/AndroidManifest.xml --java $B/gen $B/res.zip --min-sdk-version 26 --target-sdk-version 34 --version-code 5 --version-name 1.3.1
javac -encoding UTF-8 -source 8 -target 8 -Xlint:-options -bootclasspath $T/android.jar:/home/claude/stub/classes -d $B/classes $(find app/src $B/gen -name "*.java") 2>&1 | grep -v "Picked up" || true
java -cp $T/d8.jar com.android.tools.r8.D8 --release --min-api 26 --lib $T/android.jar --output $B/dex $(find $B/classes -name "*.class") 2>&1 | grep -v "Picked up" || true
cp $B/base.apk $B/unsigned.apk
(cd $B/dex && zip -q -X ../unsigned.apk classes.dex)
python3 /home/claude/zipalign.py $B/unsigned.apk $B/aligned.apk
