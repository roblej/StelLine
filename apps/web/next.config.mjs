/** @type {import('next').NextConfig} */
const nextConfig = {
  allowedDevOrigins: ['192.168.0.6'],
  async rewrites() {
    const backendUrl = process.env.BACKEND_URL ?? 'http://localhost:8080';
    return [{ source: '/api/:path*', destination: `${backendUrl}/api/:path*` }];
  }
};

export default nextConfig;
