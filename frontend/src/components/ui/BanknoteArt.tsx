// Fine engraved curves, independent of account data.
export function BanknoteArt() {
  return (
    <svg
      className="art"
      viewBox="0 0 680 220"
      preserveAspectRatio="none"
      aria-hidden="true"
      fill="none"
    >
      {Array.from({ length: 68 }, (_, i) => (
        <path
          key={i}
          stroke="#9bf5cd"
          strokeWidth=".85"
          opacity={0.16 + i / 180}
          d={`M -10 ${190 + i * 1.8} C 185 ${170 - i * 3.3} 265 ${380 - i * 5.6} 440 ${110 + i * 1.3} S 620 ${90 - i * 3} 720 ${52 + i * 1.6}`}
        />
      ))}
      {Array.from({ length: 45 }, (_, i) => (
        <path
          key={i}
          stroke="#b3f08a"
          strokeWidth=".8"
          opacity=".38"
          d={`M 20 ${265 - i * 2.5} Q 260 ${-65 + i * 4} 385 ${115 + i * 2} T 710 ${10 + i * 3}`}
        />
      ))}
    </svg>
  )
}
