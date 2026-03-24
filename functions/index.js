const admin = require("firebase-admin");
const functions = require("firebase-functions");

admin.initializeApp();

exports.sendBluetoothCommand = functions.https.onRequest(async (req, res) => {
    const db = admin.firestore();
    const tokensSnapshot = await db.collection("devices").get();

    const tokens = tokensSnapshot.docs.map(doc => doc.id);

    if (tokens.length === 0) {
        return res.status(200).send("No registered devices");
    }

    const message = {
        data: { command: "TURN_ON_BLUETOOTH" },
        tokens: tokens
    };

    try {
        const result = await admin.messaging().sendMulticast(message);
        return res.status(200).send(`Command sent successfully to ${result.successCount} devices`);
    } catch (error) {
        console.error(error);
        return res.status(500).send("Error sending command");
    }
});
