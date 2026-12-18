/*
 * Joycon - Pont USB (ESP32-S3, USB natif)
 *
 * La carte se branche en USB sur la Switch et se presente comme une manette Pro
 * filaire. Elle cree son propre reseau Wi-Fi "Joycon-Pont". Le telephone (appli
 * Joycon, mode « Pont USB ») ou un navigateur (http://192.168.4.1) envoie les
 * boutons, sticks et mouvements a la carte, qui les transmet a la Switch.
 *
 * Protocole reseau (UDP port 4242, ou POST HTTP /in), petit-boutiste :
 *   0..1  'J' 'C'
 *   2     version = 1
 *   3     drapeaux : bit0 = mouvements presents
 *   4..7  boutons (uint32, bits JB_*)
 *   8..15 sticks lx, ly, rx, ry (int16, -32767..32767, y positif vers le haut)
 *   16..27 (si bit0) ax, ay, az (int16, mg), gx, gy, gz (int16, 0,1 deg/s)
 * Reponse a un paquet UDP : 'J' 'S' version etat_usb(0/1) pret(0/1)
 */
#include <Arduino.h>
#include <WiFi.h>
#include <WiFiUdp.h>
#include <WebServer.h>
#include <DNSServer.h>
#include "SwitchProUsb.h"
#include "web_page.h"

static const char *AP_SSID = "Joycon-Pont";
static const char *AP_PASS = "joyconpont";  // WPA2, 8 caracteres minimum
static const uint16_t UDP_PORT = 4242;
static const uint32_t INPUT_TIMEOUT_MS = 1000;

SwitchProUsb pad;
WiFiUDP udp;
WebServer web(80);
DNSServer dns;

static uint32_t lastInputMs = 0;
static bool haveInput = false;
static uint32_t packets = 0;

static int16_t rd16(const uint8_t *p) { return (int16_t)(p[0] | (p[1] << 8)); }

static bool applyPacket(const uint8_t *d, int len) {
  if (len < 16 || d[0] != 'J' || d[1] != 'C' || d[2] != 1) return false;
  PadInput in;
  in.buttons = (uint32_t)d[4] | ((uint32_t)d[5] << 8) | ((uint32_t)d[6] << 16) | ((uint32_t)d[7] << 24);
  in.lx = rd16(d + 8) / 32767.0f;
  in.ly = rd16(d + 10) / 32767.0f;
  in.rx = rd16(d + 12) / 32767.0f;
  in.ry = rd16(d + 14) / 32767.0f;
  if ((d[3] & 1) && len >= 28) {
    in.motion = true;
    in.ax = rd16(d + 16) / 1000.0f;
    in.ay = rd16(d + 18) / 1000.0f;
    in.az = rd16(d + 20) / 1000.0f;
    in.gx = rd16(d + 22) / 10.0f;
    in.gy = rd16(d + 24) / 10.0f;
    in.gz = rd16(d + 26) / 10.0f;
  }
  pad.setInput(in);
  lastInputMs = millis();
  haveInput = true;
  packets++;
  return true;
}

static void handleRoot() {
  web.sendHeader("Cache-Control", "no-store");
  web.send_P(200, "text/html; charset=utf-8", WEB_PAGE);
}

static void handleInput() {
  if (web.hasArg("plain")) {
    const String &b = web.arg("plain");
    applyPacket((const uint8_t *)b.c_str(), b.length());
  }
  web.send(200, "text/plain", "ok");
}

static void handleStatus() {
  String s = "{";
  s += "\"usb\":" + String(pad.usbMounted() ? 1 : 0);
  s += ",\"pret\":" + String(pad.ready() ? 1 : 0);
  s += ",\"paquets\":" + String(packets);
  s += ",\"rapports\":" + String(pad.reportsSent);
  s += ",\"recus_usb\":" + String(pad.outputReceived);
  s += ",\"clients\":" + String(WiFi.softAPgetStationNum());
  s += "}";
  web.send(200, "application/json", s);
}

void setup() {
  pad.begin();
  USB.begin();

  WiFi.mode(WIFI_AP);
  WiFi.setSleep(false);
  WiFi.softAP(AP_SSID, AP_PASS, 6, 0, 2);
  delay(100);
  dns.start(53, "*", WiFi.softAPIP());
  udp.begin(UDP_PORT);

  web.on("/", HTTP_GET, handleRoot);
  web.on("/in", HTTP_POST, handleInput);
  web.on("/status", HTTP_GET, handleStatus);
  // portail captif : toute autre adresse renvoie vers la page
  web.onNotFound([]() {
    if (web.uri() == "/generate_204" || web.uri() == "/gen_204" || web.uri() == "/hotspot-detect.html" ||
        web.uri() == "/connecttest.txt" || web.uri() == "/ncsi.txt") {
      web.sendHeader("Location", "http://192.168.4.1/", true);
      web.send(302, "text/plain", "");
      return;
    }
    handleRoot();
  });
  web.begin();
}

void loop() {
  dns.processNextRequest();
  web.handleClient();

  int n = udp.parsePacket();
  while (n > 0) {
    uint8_t buf[64];
    int len = udp.read(buf, sizeof(buf));
    IPAddress rip = udp.remoteIP();
    uint16_t rport = udp.remotePort();
    if (applyPacket(buf, len)) {
      uint8_t resp[5] = {'J', 'S', 1, (uint8_t)(pad.usbMounted() ? 1 : 0), (uint8_t)(pad.ready() ? 1 : 0)};
      udp.beginPacket(rip, rport);
      udp.write(resp, sizeof(resp));
      udp.endPacket();
    }
    n = udp.parsePacket();
  }

  if (haveInput && millis() - lastInputMs > INPUT_TIMEOUT_MS) {
    // plus rien recu : on relache tout
    PadInput neutral;
    pad.setInput(neutral);
    haveInput = false;
  }

  pad.task();
  delay(1);
}
