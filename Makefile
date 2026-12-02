.PHONY: check android server relay

check:
	./scripts/check.sh

android:
	cd android && ./gradlew :app:uiCheck :app:lintDebug :app:assembleDebug :app:compileDebugAndroidTestKotlin --console=plain

server:
	cd server && python -m pytest -q

relay:
	cd relay && npm ci && npm run typecheck && npm test
