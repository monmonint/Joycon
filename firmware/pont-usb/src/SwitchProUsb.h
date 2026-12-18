/*
 * Joycon - Pont USB : emulation d'une manette Pro filaire (USB) pour Nintendo Switch.
 *
 * Code original. Le protocole USB de la manette Pro (poignee de main 0x80,
 * sous-commandes, lecture SPI, rapports 0x30 avec centrale inertielle) est
 * implemente d'apres la documentation publique de retro-ingenierie
 * dekuNukem/Nintendo_Switch_Reverse_Engineering (USB-HID-Notes.md,
 * bluetooth_hid_subcommands_notes.md, spi_flash_notes.md). Le comportement a ete
 * compare avec le pilote Switch Pro de GP2040-CE (licence MIT,
 * OpenStickCommunity/GP2040-CE), dont aucun code n'est copie.
 */
#pragma once
#include <Arduino.h>
#include "USB.h"
#include "USBHID.h"
#include "esp32-hal-tinyusb.h"

struct PadInput {
  uint32_t buttons = 0;   // bits JB_*
  float lx = 0, ly = 0;   // -1..1, y positif vers le haut
  float rx = 0, ry = 0;
  bool motion = false;
  float ax = 0, ay = 0, az = 1;  // g
  float gx = 0, gy = 0, gz = 0;  // deg/s
};

// Bits du paquet reseau (communs a l'appli Android et a la page web)
enum {
  JB_Y = 0, JB_X, JB_B, JB_A,
  JB_L, JB_ZL, JB_R, JB_ZR,
  JB_MINUS, JB_PLUS, JB_L3, JB_R3,
  JB_HOME, JB_CAPTURE,
  JB_UP, JB_DOWN, JB_LEFT, JB_RIGHT,
  JB_SL, JB_SR,
};

class SwitchProUsb : public USBHIDDevice {
 public:
  SwitchProUsb();
  void begin();
  void setInput(const PadInput &in) { input = in; }
  // A appeler souvent dans loop()
  void task();
  bool ready() const { return isReady; }
  bool usbMounted() { return tud_mounted(); }
  uint32_t reportsSent = 0;
  uint32_t outputReceived = 0;

  uint16_t _onGetDescriptor(uint8_t *buffer) override;
  void _onOutput(uint8_t report_id, const uint8_t *buffer, uint16_t len) override;
  void _onSetFeature(uint8_t report_id, const uint8_t *buffer, uint16_t len) override;

 private:
  USBHID hid;
  PadInput input;
  uint8_t spi[0x1000];  // zone 0x6000..0x6FFF (configuration d'usine)
  uint8_t mac[6] = {0x7C, 0xBB, 0x8A, 0x4A, 0x4F, 0x59};

  volatile bool replyPending = false;
  uint8_t replyId = 0;
  uint8_t reply[63];
  bool identifyPending = true;
  bool isReady = false;
  bool imuEnabled = false;
  uint8_t timer = 0;
  uint32_t lastSend = 0;
  portMUX_TYPE mux = portMUX_INITIALIZER_UNLOCKED;

  void handleOutput(const uint8_t *d, uint16_t len);
  void handleUsbCommand(uint8_t sub);
  void handleSubcommand(const uint8_t *d, uint16_t len);
  void queueReply(uint8_t id, const uint8_t *payload63);
  void readSpi(uint8_t *dest, uint32_t addr, uint8_t size);
  void fillStandard(uint8_t *r);
  bool sendReportId(uint8_t id, const uint8_t *payload63);
};
