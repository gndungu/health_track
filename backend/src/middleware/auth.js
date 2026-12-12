import { verifyAccessToken } from '../services/tokens.js';

/** Requires a valid access token. Sets req.userId. */
export function requireAuth(req, res, next) {
  const header = req.get('authorization') ?? '';
  const [scheme, token] = header.split(' ');
  if (scheme !== 'Bearer' || !token) {
    return res.status(401).json({ message: 'Not logged in' });
  }
  try {
    req.userId = verifyAccessToken(token);
    next();
  } catch {
    // 401 tells the app to use its refresh token and retry.
    res.status(401).json({ message: 'Session expired' });
  }
}
