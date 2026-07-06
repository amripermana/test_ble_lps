#include <Arduino.h>
#include <SPI.h>
#include <DW1000Ng.hpp>
#include <DW1000NgUtils.hpp>
#include <DW1000NgTime.hpp>
#include <DW1000NgConstants.hpp>
#include <DW1000NgRanging.hpp>
#include <DW1000NgRTLS.hpp>

#define LEN_DATA 25
#define POLL 0
#define POLL_ACK 1
#define RANGE 2
#define RANGE_REPORT 3
#define RANGE_FAILED 255

const uint8_t led = 8;
const uint8_t PIN_RST = 10; 
const uint8_t PIN_IRQ = 3; 
const uint8_t PIN_SS = 7; 

char EUI[] = "DE:13:06:26:00:00:00:05";
unsigned long lastMillis = 0;
volatile boolean sentAck = false;
volatile boolean receivedAck = false;
volatile byte expectedMsgId = POLL;
boolean protocolFailed = false;
uint16_t PAN_ID = 0xDEDE;
// timestamps to remember
uint64_t timePollSent;
uint64_t timePollReceived;
uint64_t timePollAckSent;
uint64_t timePollAckReceived;
uint64_t timeRangeSent;
uint64_t timeRangeReceived;
uint32_t lastActivity;
uint32_t resetPeriod = 250; //250
uint16_t replyDelayTimeUS = 3000;
uint8_t currentAnchor = 0x01;
double anchorDistance[3];

//dummy
bool toAck = false;


byte tx_packet[25] = {0x41, 0x88, 0x01, 0xDE, 0xDE,
                    0x00, 0x00, 0x05, 0x00, 0x00, 
                    0x00, 0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00};

byte rx_buff[25] =  {0x00, 0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00, 
                    0x00, 0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00,
                    0x00, 0x00, 0x00, 0x00, 0x00};

enum TWR_STATUS{
    TWR_FINISH,
    TWR_FAIL,
    TWR_WAIT,
    TWR_IDLE,
    TWR_COMPLETE
};

TWR_STATUS twrStatus = TWR_IDLE;

device_configuration_t DEFAULT_CONFIG = {
    false,
    true,
    true,
    true,
    false,
    SFDMode::STANDARD_SFD,
    Channel::CHANNEL_5,
    DataRate::RATE_850KBPS,
    PulseFrequency::FREQ_16MHZ,
    PreambleLength::LEN_256,
    PreambleCode::CODE_3
};

frame_filtering_configuration_t FRAME_FILTER_CONFIG = {
    false,
    false,
    true,
    false,
    false,
    false,
    false,
    false
};

interrupt_configuration_t DEFAULT_INTERRUPT_CONFIG = {
    true,
    true,
    true,
    false,
    true
};


void initDW1000();
void printModulInfo();
void noteActivity();
void resetInactive();
void StartTwr();
// void txHandler();
// void rxHandler();
void transmitPollAck();
void receiver();
void rawReceiveNonBlocking();


void setup() {
  Serial.begin(115200);
  delay(2000);
  pinMode(led, OUTPUT);

  initDW1000();
  printModulInfo();
}

void loop() {
  if(twrStatus == TWR_IDLE){
    StartTwr(currentAnchor);
  }
  else if(twrStatus == TWR_COMPLETE){
    Serial.print("A1 Dist : ");
    Serial.println(anchorDistance[0], 3);
    Serial.print("A2 Dist : ");
    Serial.println(anchorDistance[1], 3);
    Serial.print("A3 Dist : ");
    Serial.println(anchorDistance[2], 3);
    twrStatus = TWR_IDLE;
  }

  //TODO 
  /*
    - tambahkan retry count
    - tambahkan fungsi untuk handling perhitungan position setelah anchor 3 
  */

//   if(receivedAck){
//     digitalWrite(led, digitalRead(led) ^ 1);
//     Serial.println("Data Received");
//     DW1000Ng::startReceive();
//     receivedAck = false;
//   }

}


void initDW1000() {
  Serial.println(F("***Defend TAG01***"));
  //DW1000Ng::initializeNoInterrupt(PIN_SS, PIN_RST);
  DW1000Ng::initialize(PIN_SS, PIN_IRQ, PIN_RST);
  DW1000Ng::applyConfiguration(DEFAULT_CONFIG);
  DW1000Ng::enableFrameFiltering(FRAME_FILTER_CONFIG);
  DW1000Ng::setEUI(EUI);
  DW1000Ng::setNetworkId(PAN_ID);
  DW1000Ng::setDeviceAddress(0x0005);
  DW1000Ng::setAntennaDelay(16493); //16436
  DW1000Ng::setPreambleDetectionTimeout(15); //15
  DW1000Ng::setSfdDetectionTimeout(0); //273
  DW1000Ng::setReceiveFrameWaitTimeoutPeriod(0); //2000
  DW1000Ng::applyInterruptConfiguration(DEFAULT_INTERRUPT_CONFIG);
  DW1000Ng::attachSentHandler(txHandler);
  DW1000Ng::attachReceivedHandler(rxHandler);
  uint32_t manualPower = 0xBFBFBFBF; 
  DW1000Ng::setTXPower(manualPower);
  Serial.println(F("[Info] Committed Configuration")); 
  receiver();
  noteActivity();
}

void printModulInfo() {
  //Modul Info
  char msg[128];
  Serial.println("=== Modul Info ===");
  DW1000Ng::getPrintableDeviceIdentifier(msg);
  Serial.print("Device ID: "); Serial.println(msg);
  DW1000Ng::getPrintableExtendedUniqueIdentifier(msg);
  Serial.print("Unique ID: "); Serial.println(msg);
  DW1000Ng::getPrintableNetworkIdAndShortAddress(msg);
  Serial.print("Network ID & Device Address: "); Serial.println(msg);
  DW1000Ng::getPrintableDeviceMode(msg);
  Serial.print("Device mode: "); Serial.println(msg); 
  Serial.println("=============");   
}

void StartTwr(uint8_t anchor_id){
  tx_packet[5] = anchor_id;
  if (!sentAck && !receivedAck) {
      // check if inactive
      if (millis() - lastActivity > resetPeriod) {
          resetInactive();
          //Serial.println("RESET TWR");
      }
      return;
  }
  // continue on any success confirmation
  if (sentAck) {
      sentAck = false;
      //byte msgId = rx_buff[9];
      if (tx_packet[9] == POLL_ACK) {
          timePollAckSent = DW1000Ng::getTransmitTimestamp();
      }
      noteActivity();
      DW1000Ng::startReceive();
  }
  if (receivedAck) {
      receivedAck = false;
      // get message and parse
      Serial.print("Received From : ");
      Serial.println(rx_buff[7], HEX);
      DW1000Ng::getReceivedData(rx_buff, LEN_DATA);
      byte msgId = rx_buff[9];
      if (msgId != expectedMsgId) {
          // unexpected message, start over again (except if already POLL)
          protocolFailed = true;
          expectedMsgId = POLL;
          Serial.print("procotol failed msgId : ");
          Serial.println(msgId, HEX);
          Serial.print("expected : ");
          Serial.println(expectedMsgId, HEX);

      }
      if (msgId == POLL) {
          // on POLL we (re-)start, so no protocol failure
          //Serial.println("Masuk POLL");
          protocolFailed = false;
          timePollReceived = DW1000Ng::getReceiveTimestamp();
          expectedMsgId = RANGE;
          transmitPollAck();
          noteActivity();
        //   Serial.print("expected at poll : ");
        //   Serial.println(expectedMsgId, HEX);
      }
      else if (msgId == RANGE) {
        //Serial.println("Masuk RANGE");
        timeRangeReceived = DW1000Ng::getReceiveTimestamp();
        expectedMsgId = POLL;
        if (!protocolFailed) {
            timePollSent = DW1000NgUtils::bytesAsValue(rx_buff + 10, LENGTH_TIMESTAMP);
            timePollAckReceived = DW1000NgUtils::bytesAsValue(rx_buff + 15, LENGTH_TIMESTAMP);
            timeRangeSent = DW1000NgUtils::bytesAsValue(rx_buff + 20, LENGTH_TIMESTAMP);

            //uint64_t dummy_timePollReceived    = 1000000107ULL;
            //uint64_t dummy_timePollAckSent     = 1191668331ULL;
            //uint64_t dummy_timeRangeReceived   = 1383336769ULL;
            // (re-)compute range as two-way ranging is done
            double distance = DW1000NgRanging::computeRangeAsymmetric(timePollSent,
                                                        timePollReceived, 
                                                        timePollAckSent, 
                                                        timePollAckReceived, 
                                                        timeRangeSent, 
                                                        timeRangeReceived);
            /* Apply simple bias correction */
            //distance = DW1000NgRanging::correctRange(distance);

            // Serial.print("Distance : ");
            // Serial.print(distance, 3);
            // Serial.println(" m");
            if(currentAnchor == rx_buff[7]){
                anchorDistance[currentAnchor] = distance;
                currentAnchor++;
                twrStatus = TWR_IDLE;
                Serial.print("Distance from Anchor ");
                Serial.print(currentAnchor-1);
                Serial.print(" : ");
                Serial.println(distance, 3);
                // set to >3 is anchor C ready
                if(currentAnchor > 2){
                    twrStatus = TWR_COMPLETE;
                    currentAnchor = 1;
                }
            }
            else{
                Serial.println("Wrong ANCHOR ID");
                //TODO Reset protocol and ++ retry count
                currentAnchor = 1;
            }

            
            
        }
        else {
            //transmitRangeFailed();
            expectedMsgId = POLL;
            Serial.println("protocol failed last");
            twrStatus = TWR_IDLE;

            //TODO Reset protocol and ++ retry count
        }
        noteActivity();
    }
  }
}

void transmitPollAck() {
    tx_packet[9] = POLL_ACK;
    // uint8_t packet[10];
    // packet[0] = 0x41; // FCF LOW
    // packet[1] = 0x88; // FCF HIGH
    // packet[2] = 0x01; // SEQ NUM
    // // 3. Destination PAN ID (Network ID) -> Diisi secara Little-Endian (Byte rendah dulu)
    // packet[3] = 0xDE; 
    // packet[4] = 0xDE;
    // // 4. Destination Address (Receiver)
    // packet[5] = 0x01; // Byte rendah dari 0x0002
    // packet[6] = 0x00; // Byte tinggi dari 0x0002
    // // 5. Source Address (Sender) -> PAN ID asal dilewati karena ada PAN Compression
    // packet[7] = 0x05; // Byte rendah dari 0x0001
    // packet[8] = 0x00; // Byte tinggi dari 0x0001
    // // 6. Isi Data / Payload Anda (Mulai dari indeks ke-9)
    // packet[9]  = POLL_ACK;
    DW1000Ng::setTransmitData(tx_packet, LEN_DATA);
    DW1000Ng::startTransmit();
    // Serial.print("packet 7 : ");
    // Serial.println(tx_packet[7]);
}

void receiver() {
    DW1000Ng::forceTRxOff();
    // so we don't need to restart the receiver manually
    DW1000Ng::startReceive();
}

void noteActivity() {
    // update activity timestamp, so that we do not reach "resetPeriod"
    lastActivity = millis();
}

void resetInactive() {
    // anchor listens for POLL
    expectedMsgId = POLL;
    receiver();
    noteActivity();
}

void txHandler() {
    // status change on sent success
    sentAck = true;
}

void rxHandler() {
    // status change on received success
    receivedAck = true;
    //digitalWrite(led, digitalRead(led) ^ 1);
}

/*
//RAW RECEIVE
void rawReceive(){
    while(!DW1000NgRTLS::receiveFrame()) {
        // yield();
        delay(1);
    }
    digitalWrite(led, digitalRead(led) ^ 1);
    DW1000Ng::clearReceiveStatus();
    String data = "";
    DW1000Ng::getReceivedData(data);
    Serial.print("Data is ... "); Serial.println(data);
    Serial.print("RX power is [dBm] ... "); Serial.println(DW1000Ng::getReceivePower());
    Serial.print("Signal quality is ... "); Serial.println(DW1000Ng::getReceiveQuality());
}
*/

/*
void rawReceiveNonBlocking() {
    // 1. Cek apakah ada data masuk (Bisa lewat pengecekan register status)
    if (DW1000Ng::isReceiveDone()) {
        digitalWrite(led, digitalRead(led) ^ 1);
        
        // 2. Dapatkan panjang datanya
        size_t dataLength = DW1000Ng::getReceivedDataLength();
        uint8_t local_rx_buff[dataLength];
        
        // 3. AMBIL DATA DULU
        DW1000Ng::getReceivedData(local_rx_buff, dataLength);
        
        // 4. BARU BERSIHKAN STATUS REGISTER
        DW1000Ng::clearReceiveStatus();
        
        // Print data dalam format HEX agar biner (0x00, dll) terlihat jelas
        Serial.print("Raw Data (HEX): ");
        for (size_t i = 0; i < dataLength; i++) {
            Serial.print(local_rx_buff[i], HEX);
            Serial.print(" ");
        }
        Serial.println();
        
        Serial.print("RX power [dBm]: "); Serial.println(DW1000Ng::getReceivePower());
        Serial.print("Signal quality: "); Serial.println(DW1000Ng::getReceiveQuality());
        
        // Hidupkan kembali receiver untuk paket berikutnya
        DW1000Ng::startReceive(); 
    }
}
*/

