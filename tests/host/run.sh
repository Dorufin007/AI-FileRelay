#!/usr/bin/env bash
set -euo pipefail
project=$(cd "$(dirname "$0")/../.." && pwd)
out=$(mktemp -d)
trap 'rm -rf "$out"' EXIT
src="$project/app/src/main/java/io/filerelay/ai"
find "$project/tests/host" -name '*.java' -print0 | xargs -0 java -m jdk.compiler/com.sun.tools.javac.Main -encoding UTF-8 -d "$out" "$src/FileExport.java" "$src/ShareGrid.java" "$src/WechatPhotoActions.java" "$src/WechatPhotoWindow.java" "$src/WechatPhotoTarget.java" "$src/AttachmentControls.java" "$src/DeepSeekComposer.java" "$src/PanelPosition.java"
java -cp "$out" io.filerelay.ai.ExportChecks
java -cp "$out" io.filerelay.ai.DeepSeekComposerChecks
java -cp "$out" io.filerelay.ai.PhotoChecks
java -cp "$out" io.filerelay.ai.PanelPositionChecks
java -cp "$out" io.filerelay.ai.WechatPhotoWindowChecks
java -cp "$out" io.filerelay.ai.WechatPhotoRecordingChecks
