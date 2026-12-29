import TimelineHome from './timeline-home';
import VisitTracker from './visit-tracker';
import { getPublishedServer } from './server-api';

export const dynamic = 'force-dynamic';

export default async function Home() {
  const initialEvents = await getPublishedServer();
  return (
    <>
      <TimelineHome initialEvents={initialEvents} />
      <VisitTracker />
    </>
  );
}
