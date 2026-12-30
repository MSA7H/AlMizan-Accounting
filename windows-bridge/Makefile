CXX_WIN = i686-w64-mingw32-g++-win32
WINDRES = i686-w64-mingw32-windres
CXX_HOST = g++
PYTHON = python3

TARGET = AlMizan-PrintBridge-Win7-x86.exe
WEB_FILES = web/index.html web/styles.css web/erp_engine.js web/qr_barcode.js web/app_ui.js

WIN_FLAGS = -O2 -std=c++17 -Wall -Wextra -D_WIN32_WINNT=0x0601 -DUNICODE -D_UNICODE -m32 -mwindows -municode
WIN_LDFLAGS = -s -static -static-libgcc -static-libstdc++ -Wl,--subsystem,windows:5.01
WIN_LIBS = -lws2_32 -lwinspool -lgdiplus -lgdi32 -luser32 -lshell32 -lole32 -ladvapi32 -liphlpapi

all: $(TARGET)

src/web_app_bundle.h: $(WEB_FILES) tools/bundle_web.py
	$(PYTHON) tools/bundle_web.py

res/bridge_res.o: res/bridge.rc res/app.ico
	$(WINDRES) -I res res/bridge.rc -O coff -o res/bridge_res.o

$(TARGET): src/main.cpp src/win_printer.cpp src/bridge_protocol.cpp src/sync_hub.cpp src/bridge_protocol.h src/win_printer.h src/sync_hub.h src/web_app_bundle.h res/bridge_res.o
	$(CXX_WIN) $(WIN_FLAGS) src/main.cpp src/win_printer.cpp src/bridge_protocol.cpp src/sync_hub.cpp res/bridge_res.o -o $(TARGET) $(WIN_LDFLAGS) $(WIN_LIBS)

test: src/web_app_bundle.h
	$(CXX_HOST) -O2 -std=c++17 -Wall -Wextra src/bridge_protocol.cpp src/sync_hub.cpp tests/test_protocol.cpp -o test_protocol && ./test_protocol
	node tests/test_erp_engine.js

clean:
	rm -f $(TARGET) res/bridge_res.o test_protocol src/web_app_bundle.h
