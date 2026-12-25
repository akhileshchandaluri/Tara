package dev.tara.engine

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

/** All of these were made up for this test, in the way such messages are usually written. */
class BaitTest {
    private val tricks = listOf(
        "Your KYC has expired and your account will be blocked today. Update it now at http://kyc-update.example/in to keep using it.",
        "Your debit card is suspended due to incomplete KYC, verify at https://card-verify.in/kyc",
        "Dear customer your SBI account will be blocked today. Update your PAN card immediately http://sbi-kyc-update.xyz/login",
        "Dear Consumer, your electricity power will be disconnected tonight at 9.30 pm because your previous month bill was not updated. Please immediately contact our electricity officer 98765 01234",
        "India Post: your parcel could not be delivered due to incomplete address. Update within 24 hours: https://indiapost-track.top/in",
        "Congratulations! You have won Rs 25,00,000 in KBC lucky draw. To claim pay registration fee Rs 12,500. Contact manager 9876501234 on WhatsApp",
        "Hi I am HR from Global Media. We offer part time job, earn Rs 3000 to 8000 daily by liking YouTube videos. Contact on Telegram t.me/globalhr22",
        "Your HDFC netbanking will be suspended. Complete KYC now bit.ly/3hdfckyc",
        "I have sent you 5000 by mistake. Please scan this QR code and enter your UPI pin to receive the refund",
        "This is CBI officer Sharma. A case of money laundering is registered on your Aadhaar. You are under digital arrest, stay on video call and transfer the amount for verification",
        "Hi mom, this is my new number, my phone is broken. Can you send me 20000 rs urgently? I will explain later",
        "Your income tax refund of Rs 15,490 has been approved. Verify your account number to claim: http://incometax-refund.online",
        "Your SIM will be deactivated in 24 hours. To continue the service share the OTP you just received with our executive",
        "RTO challan pending Rs 500. Download the app to pay: RTO_Challan.apk",
        "Dear user, your reward points worth Rs 9,980 expire today. Redeem now https://hdfc-rewards.live/redeem",
        "Instant loan approved Rs 5,00,000 without documents. Click http://quick-cash.top/apply now",
        "Please install AnyDesk so our bank executive can help you with your KYC update",
        "FedEx: your package from Mumbai contains illegal items. Police case will be registered. Call customs officer immediately 9123456780",
        "We tried to deliver your parcel but failed. Pay Rs 25 redelivery fee: https://dhl-in.click/pay",
        "Your Paytm KYC has expired. Your wallet will be closed within 24 hours. Call 9988776655 to update",
        "Work from home! Guaranteed returns, deposit 1000 rs and get 3000 rs today. Join telegram now",
        "Dear sir your credit card is on hold, send card number and cvv to activate it again",
        "Your YONO account is blocked, please update PAN here https://yono-sbi.site",
        "You are selected as the winner of Amazon lucky customer reward. Claim here: http://amazon-gift.win/x7"
    )
    private val fine = listOf(
        "Your KYC is due and your account may be restricted after 31 March. Update it at your branch or on https://www.hdfcbank.com/kyc",
        "Your Netflix account is on hold because the last payment failed. Update your card at netflix.com/billing",
        "Your FASTag will be blocked if the KYC is not complete. Do it on https://fastag.ihmcl.nic.in",
        "The hostel gym account will be closed on Sunday for cleaning, see you on Monday",
        "Your Google Account will be deleted after two years without use. More on https://support.google.com/accounts",
        "482913 is the OTP for your transaction of Rs 1,240.00 at AMAZON on your HDFC Bank card. Do not share this OTP with anyone. Bank never calls for OTP.",
        "Rs 540.00 debited from A/c XX1234 on 25-12-26 to VPA udupi@upi. Not you? Call 18002586161. -Axis Bank",
        "Your order is out for delivery. Share OTP 4417 with the delivery partner to receive your package.",
        "Your Uber PIN is 8821. Share this PIN with your driver to start the trip.",
        "Hey, are you coming today? Send me the notes asap, exam is tomorrow!",
        "Can you send me 200 rs for the cab, will give you tomorrow",
        "Your electricity bill of Rs 1,284 for December is due on 5 Jan. Pay on the BESCOM app. Ignore if paid.",
        "Your parcel from Flipkart has been delivered. Rate your experience in the app.",
        "Happy birthday!! Congratulations on the new job, party when?",
        "Congratulations! Your application for the summer internship has been shortlisted. The interview is on Monday at 10 am, room 204.",
        "SBI: Your KYC is updated successfully. For any query visit your branch or https://sbi.co.in",
        "Your FASTag balance is low. Recharge soon to avoid delays at the toll. -HDFC Bank",
        "Airtel: Your pack expires today. Recharge with 299 for unlimited calls: https://www.airtel.in/recharge",
        "Dear customer, your credit card statement is ready. Total due Rs 8,430, minimum due Rs 430, due date 12 Jan. View in the app.",
        "Refund of Rs 499 for your cancelled order has been processed. It will reach your account in 3 to 5 days.",
        "Meeting moved to 4 pm, please join within 10 minutes of the start: https://meet.google.com/abc-defg-hij",
        "Mom: call me right now, urgent",
        "Your appointment with Dr Rao is confirmed for tomorrow 11:30. Please arrive 10 minutes early. For changes call 080 4123 4567.",
        "Lost my phone yesterday :( got it back today, was in the canteen",
        "Swiggy: 60% OFF up to 120 today only! Order now https://swiggy.com/offers",
        "Your train 12658 is running late by 25 min. Platform 4. Have a safe journey. IRCTC",
        "Please update the README and share the link with me before 5 pm",
        "The delivery failed because nobody was at home. We will try again tomorrow. Track it in the Amazon app.",
        "Your password was changed on 25 Dec. If this wasn't you, open the app and secure your account.",
        "Netflix: your subscription will expire on 30 Dec. Renew it in the app to keep watching.",
        "Hi, this is Ravi from the hostel, this is my new number, please save it",
        "Do not share your UPI PIN or OTP with anyone, even if they say they are from the bank. Report fraud at 1930.",
        "Loan EMI of Rs 4,200 is due on 5 Jan for loan account XX8821. Keep enough balance. -ICICI Bank",
        "College fee payment of Rs 45,000 is pending. Last date 31 Dec. Pay at the accounts office or on the student portal.",
        "Can you pay the electricity bill today? They said the power will be cut if we are late again"
    )
    @Test fun catchesTricks() { val missed = tricks.filter { Bait.look(it) == null }; assertTrue("missed ${missed.size}:\n" + missed.joinToString("\n"), missed.size <= 1) }
    @Test fun leavesHonestMessagesAlone() { val wrong = fine.filter { Bait.look(it) != null }; assertEquals("alarmed for nothing:\n" + wrong.joinToString("\n") { it + " -> " + Bait.look(it)!!.why }, 0, wrong.size) }
    @Test fun saysWhy() { val v = Bait.look(tricks[0])!!; assertTrue(v.why.toString(), v.why.any { "blocked" in it } && v.why.any { "link" in it }); assertNotNull(Bait.look(tricks.first { "scan this QR code" in it })!!.advice.takeIf { "never to receive" in it }) }
    @Test fun knowsTheQuestion() {
        for (s in listOf("is this a scam", "Is this message real?", "is this link safe", "can I trust this message", "is it legit or not", "check if this is a scam", "is this real or fake", "does this look like a scam")) assertTrue(s, Bait.asked(s))
        for (s in listOf("is it raining", "open the real estate app", "turn on safe mode", "is this song good", "play fake love", "check the weather")) assertTrue(s, !Bait.asked(s))
        assertNull(Bait.look("hi"))
    }
}
