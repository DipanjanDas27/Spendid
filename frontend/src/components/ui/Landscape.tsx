export function Landscape() {
  return (
    <svg
      className="art"
      viewBox="0 0 500 300"
      preserveAspectRatio="xMidYMax slice"
      aria-hidden="true"
    >
      <circle cx="328" cy="110" r="63" fill="#ffce83" />
      <path fill="#8dc5a6" d="M0 112Q80 90 214 180T500 124V300H0Z" />
      <path fill="#599981" d="M0 235Q100 230 252 160T500 128V300H0Z" />
      <path fill="#226b59" d="M0 162Q126 123 286 225T500 172V300H0Z" />
      <path fill="#11483d" d="M0 262Q218 265 342 212T500 174V300H0Z" />
      {Array.from({ length: 12 }, (_, i) => (
        <path
          key={i}
          d={`M-40 ${206 + i * 6} Q90 ${130 + i * 7} 240 ${230 + i * 5} T550 ${145 + i * 11}`}
          fill="none"
          stroke="#dbf1c1"
          opacity=".4"
        />
      ))}
    </svg>
  )
}
