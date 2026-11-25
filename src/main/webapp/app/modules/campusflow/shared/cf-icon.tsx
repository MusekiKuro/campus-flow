import React from 'react';

export type CfIconName =
  | 'home'
  | 'folder'
  | 'tasks'
  | 'review'
  | 'users'
  | 'search'
  | 'bell'
  | 'user'
  | 'logout'
  | 'menu'
  | 'close'
  | 'panel-left'
  | 'chevron-left'
  | 'chevron-right'
  | 'calendar'
  | 'flag'
  | 'check'
  | 'file'
  | 'message'
  | 'award'
  | 'edit'
  | 'plus'
  | 'settings'
  | 'shield'
  | 'grid'
  | 'arrow-right'
  | 'clock'
  | 'chart';

const drawings: Record<CfIconName, React.ReactNode> = {
  home: (
    <>
      <path d="m3 10 9-7 9 7v10a1 1 0 0 1-1 1H4a1 1 0 0 1-1-1z" />
      <path d="M9 21v-7h6v7" />
    </>
  ),
  folder: <path d="M3 6a2 2 0 0 1 2-2h5l2 2h7a2 2 0 0 1 2 2v11a2 2 0 0 1-2 2H5a2 2 0 0 1-2-2z" />,
  tasks: (
    <>
      <rect x="3" y="3" width="18" height="18" rx="2" />
      <path d="m7 12 3 3 7-7" />
    </>
  ),
  review: (
    <>
      <path d="M4 4h16v16H4zM8 9h8M8 13h5" />
      <path d="m15 16 2 2 3-4" />
    </>
  ),
  users: (
    <>
      <circle cx="9" cy="8" r="3" />
      <path d="M3 20v-2a6 6 0 0 1 12 0v2M17 5a3 3 0 0 1 0 6M17 14a5 5 0 0 1 4 5v1" />
    </>
  ),
  search: (
    <>
      <circle cx="10.5" cy="10.5" r="6.5" />
      <path d="m16 16 5 5" />
    </>
  ),
  bell: (
    <>
      <path d="M18 8a6 6 0 0 0-12 0c0 7-3 8-3 9h18c0-1-3-2-3-9ZM10 21h4" />
    </>
  ),
  user: (
    <>
      <circle cx="12" cy="8" r="4" />
      <path d="M4 21v-2a8 8 0 0 1 16 0v2" />
    </>
  ),
  logout: (
    <>
      <path d="M10 3H5a2 2 0 0 0-2 2v14a2 2 0 0 0 2 2h5M14 7l5 5-5 5M19 12H9" />
    </>
  ),
  menu: <path d="M4 6h16M4 12h16M4 18h16" />,
  close: <path d="M5 5 19 19M19 5 5 19" />,
  'panel-left': (
    <>
      <rect x="3" y="3" width="18" height="18" rx="2" />
      <path d="M9 3v18" />
    </>
  ),
  'chevron-left': <path d="m15 18-6-6 6-6" />,
  'chevron-right': <path d="m9 18 6-6-6-6" />,
  calendar: (
    <>
      <rect x="3" y="5" width="18" height="16" rx="2" />
      <path d="M7 3v4M17 3v4M3 10h18" />
    </>
  ),
  flag: (
    <>
      <path d="M5 22V4M5 5c6-4 8 3 15-1v11c-7 4-9-3-15 1" />
    </>
  ),
  check: <path d="m4 12 5 5L20 6" />,
  file: (
    <>
      <path d="M5 3h9l5 5v13H5zM14 3v5h5M8 13h8M8 17h8" />
    </>
  ),
  message: <path d="M4 4h16v13H9l-5 4z" />,
  award: (
    <>
      <circle cx="12" cy="8" r="5" />
      <path d="m8 12-2 9 6-3 6 3-2-9" />
    </>
  ),
  edit: (
    <>
      <path d="M4 20h16M5 16 16 5l3 3-11 11H5zM15 6l3 3" />
    </>
  ),
  plus: <path d="M12 4v16M4 12h16" />,
  settings: (
    <>
      <circle cx="12" cy="12" r="3" />
      <path d="M12 2v2M12 20v2M4.9 4.9l1.4 1.4m11.4 11.4 1.4 1.4M2 12h2m16 0h2M4.9 19.1l1.4-1.4M17.7 6.3l1.4-1.4" />
    </>
  ),
  shield: (
    <>
      <path d="m12 2 9 4v6c0 5-3 8-9 10-6-2-9-5-9-10V6z" />
      <path d="m8 12 3 3 5-6" />
    </>
  ),
  grid: (
    <>
      <rect x="3" y="3" width="7" height="7" rx="1" />
      <rect x="14" y="3" width="7" height="7" rx="1" />
      <rect x="3" y="14" width="7" height="7" rx="1" />
      <rect x="14" y="14" width="7" height="7" rx="1" />
    </>
  ),
  'arrow-right': <path d="M4 12h16m-7-7 7 7-7 7" />,
  clock: (
    <>
      <circle cx="12" cy="12" r="9" />
      <path d="M12 7v5l3 2" />
    </>
  ),
  chart: (
    <>
      <path d="M4 20h16" />
      <path d="M7 16v-5" />
      <path d="M12 16V7" />
      <path d="M17 16v-8" />
    </>
  ),
};

export const CfIcon = ({ name, size = 24, className }: { name: CfIconName; size?: number; className?: string }) => (
  <svg
    aria-hidden="true"
    className={className}
    width={size}
    height={size}
    viewBox="0 0 24 24"
    fill="none"
    stroke="currentColor"
    strokeWidth="1.8"
    strokeLinecap="round"
    strokeLinejoin="round"
  >
    {drawings[name]}
  </svg>
);

export const CfBrandMark = ({ size = 32, className }: { size?: number; className?: string }) => (
  <svg aria-hidden="true" className={className} width={size} height={size} viewBox="0 0 32 32" fill="none">
    <path d="M4 6 19 2l9 5-15 4-9-5Z" fill="currentColor" />
    <path d="M4 10v15l6 4V14l-6-4ZM14 14l14-4v6l-8 2v10l-6 3V14Z" fill="currentColor" />
  </svg>
);
