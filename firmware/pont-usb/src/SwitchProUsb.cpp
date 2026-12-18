#include "SwitchProUsb.h"
#include <string.h>
#include <math.h>

// Descripteur de rapport HID de la manette Pro (203 octets)
static const uint8_t PRO_REPORT_DESCRIPTOR[] = {
  0x05,0x01,0x15,0x00,0x09,0x04,0xA1,0x01,0x85,0x30,0x05,0x01,0x05,0x09,0x19,0x01,0x29,0x0A,0x15,0x00,0x25,0x01,0x75,0x01,0x95,0x0A,0x55,0x00,0x65,0x00,0x81,0x02,0x05,0x09,0x19,0x0B,0x29,0x0E,0x15,0x00,0x25,0x01,0x75,0x01,0x95,0x04,0x81,0x02,0x75,0x01,0x95,0x02,0x81,0x03,0x0B,0x01,0x00,0x01,0x00,0xA1,0x00,0x0B,0x30,0x00,0x01,0x00,0x0B,0x31,0x00,0x01,0x00,0x0B,0x32,0x00,0x01,0x00,0x0B,0x35,0x00,0x01,0x00,0x15,0x00,0x27,0xFF,0xFF,0x00,0x00,0x75,0x10,0x95,0x04,0x81,0x02,0xC0,0x0B,0x39,0x00,0x01,0x00,0x15,0x00,0x25,0x07,0x35,0x00,0x46,0x3B,0x01,0x65,0x14,0x75,0x04,0x95,0x01,0x81,0x02,0x05,0x09,0x19,0x0F,0x29,0x12,0x15,0x00,0x25,0x01,0x75,0x01,0x95,0x04,0x81,0x02,0x75,0x08,0x95,0x34,0x81,0x03,0x06,0x00,0xFF,0x85,0x21,0x09,0x01,0x75,0x08,0x95,0x3F,0x81,0x03,0x85,0x81,0x09,0x02,0x75,0x08,0x95,0x3F,0x81,0x03,0x85,0x01,0x09,0x03,0x75,0x08,0x95,0x3F,0x91,0x83,0x85,0x10,0x09,0x04,0x75,0x08,0x95,0x3F,0x91,0x83,0x85,0x80,0x09,0x05,0x75,0x08,0x95,0x3F,0x91,0x83,0x85,0x82,0x09,0x06,0x75,0x08,0x95,0x3F,0x91,0x83,0xC0,
};

SwitchProUsb::SwitchProUsb() : hid() {
  static bool initialized = false;
  USB.VID(0x057E);
  USB.PID(0x2009);
  USB.firmwareVersion(0x0210);
  USB.productName("Pro Controller");
  USB.manufacturerName("Nintendo Co., Ltd.");
  USB.serialNumber("000000000001");
  if (!initialized) {
    initialized = true;
    hid.addDevice(this, sizeof(PRO_REPORT_DESCRIPTOR));
  }
}

void SwitchProUsb::begin() {
  hid.begin();
  // Memoire SPI virtuelle : 0xFF par defaut
  memset(spi, 0xFF, sizeof(spi));
  auto put = [&](uint16_t addr, const uint8_t *b, size_t n) { memcpy(spi + (addr - 0x6000), b, n); };
  spi[0x6012 - 0x6000] = 0x03;  // type : manette Pro
  spi[0x6013 - 0x6000] = 0xA0;
  spi[0x601B - 0x6000] = 0x02;
  const uint8_t imuCal[] = {0xE3,0xFF,0x39,0xFF,0xED,0x01,0x00,0x40,0x00,0x40,0x00,0x40,
                            0x09,0x00,0xEA,0xFF,0xA1,0xFF,0x3B,0x34,0x3B,0x34,0x3B,0x34};
  put(0x6020, imuCal, sizeof(imuCal));
  // sticks : centre 0x800, amplitude ~0x6A4 (au-dessus des minimums de controle de la console)
  const uint8_t lstick[] = {0xA4,0x46,0x6A, 0x00,0x08,0x80, 0xA4,0x46,0x6A};
  const uint8_t rstick[] = {0x00,0x08,0x80, 0xA4,0x46,0x6A, 0xA4,0x46,0x6A};
  put(0x603D, lstick, 9);
  put(0x6046, rstick, 9);
  const uint8_t colors[] = {0x32,0x32,0x32, 0xFF,0xFF,0xFF, 0x32,0x32,0x32, 0x32,0x32,0x32};
  put(0x6050, colors, sizeof(colors));
  const uint8_t params[] = {0x50,0xFD,0x00,0x00,0xC6,0x0F, 0x0F,0x30,0x61,0xAE,0x90,0xD9,0xD4,0x14,0x54,0x41,0x15,0x54,0xC7,0x79,0x9C,0x33,0x36,0x63};
  put(0x6080, params, sizeof(params));
  put(0x6098, params + 6, 18);
  // adresse MAC derivee de la puce
  uint64_t chip = ESP.getEfuseMac();
  for (int i = 0; i < 3; i++) mac[3 + i] = (chip >> (8 * i)) & 0xFF;
}

uint16_t SwitchProUsb::_onGetDescriptor(uint8_t *buffer) {
  memcpy(buffer, PRO_REPORT_DESCRIPTOR, sizeof(PRO_REPORT_DESCRIPTOR));
  return sizeof(PRO_REPORT_DESCRIPTOR);
}

void SwitchProUsb::_onOutput(uint8_t report_id, const uint8_t *buffer, uint16_t len) {
  outputReceived++;
  if (report_id == 0) {
    handleOutput(buffer, len);
  } else {
    uint8_t tmp[64];
    tmp[0] = report_id;
    uint16_t n = len > 63 ? 63 : len;
    memcpy(tmp + 1, buffer, n);
    handleOutput(tmp, n + 1);
  }
}

void SwitchProUsb::_onSetFeature(uint8_t report_id, const uint8_t *buffer, uint16_t len) {
  _onOutput(report_id, buffer, len);
}

// d : rapport complet, d[0] = identifiant
void SwitchProUsb::handleOutput(const uint8_t *d, uint16_t len) {
  if (len < 1) return;
  switch (d[0]) {
    case 0x80:
      if (len >= 2) handleUsbCommand(d[1]);
      break;
    case 0x01:
      handleSubcommand(d, len);
      break;
    case 0x10:
    default:
      break;  // vibration seule : ignoree
  }
}

void SwitchProUsb::queueReply(uint8_t id, const uint8_t *payload63) {
  portENTER_CRITICAL(&mux);
  replyId = id;
  memcpy(reply, payload63, 63);
  replyPending = true;
  portEXIT_CRITICAL(&mux);
}

void SwitchProUsb::handleUsbCommand(uint8_t sub) {
  uint8_t r[63];
  memset(r, 0, sizeof(r));
  switch (sub) {
    case 0x01:  // identification
      r[0] = 0x01;
      r[1] = 0x00;
      r[2] = 0x03;  // manette Pro
      for (int i = 0; i < 6; i++) r[3 + i] = mac[5 - i];
      queueReply(0x81, r);
      break;
    case 0x02:  // handshake
    case 0x03:  // baudrate
      r[0] = sub;
      queueReply(0x81, r);
      break;
    case 0x04:  // desactive le timeout USB
      isReady = true;
      r[0] = sub;
      queueReply(0x30, r);
      break;
    default:
      r[0] = sub;
      queueReply(0x30, r);
      break;
  }
}

void SwitchProUsb::readSpi(uint8_t *dest, uint32_t addr, uint8_t size) {
  for (uint8_t i = 0; i < size; i++) {
    uint32_t a = addr + i;
    dest[i] = (a >= 0x6000 && a < 0x7000) ? spi[a - 0x6000] : 0xFF;
  }
}

static void putStick(uint8_t *out, float x, float y) {
  auto enc = [](float v) -> int {
    v = v < -1 ? -1 : (v > 1 ? 1 : v);
    int c = 0x800 + (int)lroundf(v * 0x6A4);
    return c < 0 ? 0 : (c > 0xFFF ? 0xFFF : c);
  };
  int sx = enc(x), sy = enc(y);
  out[0] = sx & 0xFF;
  out[1] = ((sx >> 8) & 0x0F) | ((sy & 0x0F) << 4);
  out[2] = (sy >> 4) & 0xFF;
}

static void put16(uint8_t *p, int v) {
  if (v > 32767) v = 32767;
  if (v < -32768) v = -32768;
  p[0] = v & 0xFF;
  p[1] = (v >> 8) & 0xFF;
}

// r : rapport complet avec identifiant en r[0]
void SwitchProUsb::fillStandard(uint8_t *r) {
  uint32_t b = input.buttons;
  auto on = [&](int bit) { return (b >> bit) & 1; };
  r[1] = timer++;
  r[2] = 0x80 | 0x01;  // batterie pleine, alimente en USB ; connexion Pro
  uint8_t b3 = 0, b4 = 0, b5 = 0;
  if (on(JB_Y)) b3 |= 0x01;
  if (on(JB_X)) b3 |= 0x02;
  if (on(JB_B)) b3 |= 0x04;
  if (on(JB_A)) b3 |= 0x08;
  if (on(JB_SR)) b3 |= 0x10;
  if (on(JB_SL)) b3 |= 0x20;
  if (on(JB_R)) b3 |= 0x40;
  if (on(JB_ZR)) b3 |= 0x80;
  if (on(JB_MINUS)) b4 |= 0x01;
  if (on(JB_PLUS)) b4 |= 0x02;
  if (on(JB_R3)) b4 |= 0x04;
  if (on(JB_L3)) b4 |= 0x08;
  if (on(JB_HOME)) b4 |= 0x10;
  if (on(JB_CAPTURE)) b4 |= 0x20;
  b4 |= 0x80;  // charging grip
  if (on(JB_DOWN)) b5 |= 0x01;
  if (on(JB_UP)) b5 |= 0x02;
  if (on(JB_RIGHT)) b5 |= 0x04;
  if (on(JB_LEFT)) b5 |= 0x08;
  if (on(JB_L)) b5 |= 0x40;
  if (on(JB_ZL)) b5 |= 0x80;
  r[3] = b3; r[4] = b4; r[5] = b5;
  putStick(r + 6, input.lx, input.ly);
  putStick(r + 9, input.rx, input.ry);
  r[12] = 0x80;
}

void SwitchProUsb::handleSubcommand(const uint8_t *d, uint16_t len) {
  if (len < 11) return;
  uint8_t sub = d[10];
  const uint8_t *args = d + 11;
  uint16_t nargs = len - 11;
  uint8_t r[64];
  memset(r, 0, sizeof(r));
  r[0] = 0x21;
  fillStandard(r);
  r[13] = 0x80;
  r[14] = sub;
  switch (sub) {
    case 0x02: {  // infos appareil
      r[13] = 0x82;
      r[15] = 0x04; r[16] = 0x91;
      r[17] = 0x03;
      r[18] = 0x02;
      memcpy(r + 19, mac, 6);
      r[25] = 0x01;
      r[26] = 0x02;
      break;
    }
    case 0x04:
      r[13] = 0x83;
      break;
    case 0x10: {  // lecture SPI
      if (nargs < 5) break;
      r[13] = 0x90;
      uint32_t addr = args[0] | (args[1] << 8) | (args[2] << 16) | ((uint32_t)args[3] << 24);
      uint8_t size = args[4] > 0x1D ? 0x1D : args[4];
      memcpy(r + 15, args, 5);
      r[19] = size;
      readSpi(r + 20, addr, size);
      break;
    }
    case 0x21: {  // config MCU NFC/IR
      r[13] = 0xA0;
      r[14] = 0x20;
      const uint8_t mcu[] = {0x01, 0x00, 0xFF, 0x00, 0x08, 0x00, 0x1B, 0x01};
      memcpy(r + 15, mcu, sizeof(mcu));
      r[15 + 33] = 0xC8;
      break;
    }
    case 0x31:
      r[13] = 0xB0;
      r[15] = 0x01;
      break;
    case 0x40:
      imuEnabled = nargs >= 1 && args[0] == 0x01;
      break;
    case 0x43:
      r[13] = 0xC0;
      if (nargs >= 2) { r[15] = args[0]; r[16] = args[1]; }
      break;
    case 0x50:
      r[13] = 0xD0;
      r[15] = 0x83; r[16] = 0x06;
      break;
    default:
      break;
  }
  queueReply(0x21, r + 1);
}

bool SwitchProUsb::sendReportId(uint8_t id, const uint8_t *payload63) {
  if (!hid.ready()) return false;
  bool ok = hid.SendReport(id, payload63, 63, 20);
  if (ok) reportsSent++;
  return ok;
}

void SwitchProUsb::task() {
  if (!tud_mounted()) {
    // la console a ete debranchee : on refera l'identification au prochain branchement
    return;
  }
  uint32_t now = millis();
  if (replyPending) {
    uint8_t id, buf[63];
    portENTER_CRITICAL(&mux);
    id = replyId;
    memcpy(buf, reply, 63);
    portEXIT_CRITICAL(&mux);
    if (sendReportId(id, buf)) {
      portENTER_CRITICAL(&mux);
      replyPending = false;
      portEXIT_CRITICAL(&mux);
    }
    return;
  }
  if (identifyPending) {
    uint8_t r[63];
    memset(r, 0, sizeof(r));
    r[0] = 0x01; r[1] = 0x00; r[2] = 0x03;
    for (int i = 0; i < 6; i++) r[3 + i] = mac[5 - i];
    if (sendReportId(0x81, r)) identifyPending = false;
    return;
  }
  if (now - lastSend < 8) return;
  uint8_t r[64];
  memset(r, 0, sizeof(r));
  r[0] = 0x30;
  fillStandard(r);
  if (imuEnabled && input.motion) {
    int acc[3] = {(int)lroundf(input.ax * 4096.0f), (int)lroundf(input.ay * 4096.0f), (int)lroundf(input.az * 4096.0f)};
    int gyr[3] = {(int)lroundf(input.gx / 0.070f), (int)lroundf(input.gy / 0.070f), (int)lroundf(input.gz / 0.070f)};
    for (int f = 0; f < 3; f++) {
      uint8_t *p = r + 13 + f * 12;
      for (int i = 0; i < 3; i++) put16(p + i * 2, acc[i]);
      for (int i = 0; i < 3; i++) put16(p + 6 + i * 2, gyr[i]);
    }
  } else if (imuEnabled) {
    // immobile, a plat : gravite sur Z
    for (int f = 0; f < 3; f++) put16(r + 13 + f * 12 + 4, 4096);
  }
  if (sendReportId(0x30, r + 1)) lastSend = now;
}
