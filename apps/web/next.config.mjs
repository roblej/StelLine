/** @type {import('next').NextConfig} */
const nextConfig = {
  allowedDevOrigins: (process.env.NEXT_ALLOWED_DEV_ORIGINS ?? '').split(',').map((s) => s.trim()).filter(Boolean),
  async rewrites() {
    const backendUrl = process.env.BACKEND_URL ?? 'http://localhost:8080';
    return [{ source: '/api/:path*', destination: `${backendUrl}/api/:path*` }];
  }
};

export default nextConfig;
