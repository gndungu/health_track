import nodemailer from 'nodemailer';
import { config } from '../config.js';

const transport = config.smtp.host
  ? nodemailer.createTransport({
      host: config.smtp.host,
      port: config.smtp.port,
      secure: config.smtp.secure,
      auth: config.smtp.user ? { user: config.smtp.user, pass: config.smtp.pass } : undefined,
    })
  : null;

export async function sendResetCode(email, name, code) {
  const text =
    `Hello ${name},\n\n` +
    `Your HealthTrack password reset code is: ${code}\n\n` +
    `It expires in 15 minutes. If you didn't ask to reset your password, you can ignore this email.\n`;

  if (!transport) {
    if (config.isProd) {
      console.error('SMTP is not configured; password reset email was NOT sent.');
    } else {
      console.log(`[dev] Password reset code for ${email}: ${code}`);
    }
    return;
  }
  await transport.sendMail({ from: config.smtp.from, to: email, subject: 'Your HealthTrack reset code', text });
}
