"use client";

type PasswordStrengthProps = {
  password: string;
  score: number;
  label: string;
};

export function PasswordStrength({
  password,
  score,
  label,
}: PasswordStrengthProps) {
  if (!password) return null;

  return (
    <div className="strength" aria-live="polite">
      <div className="strength-bars" aria-hidden="true">
        {Array.from({ length: 5 }).map((_, index) => (
          <span
            key={index}
            className={`strength-bar ${index < score ? `level-${score}` : ""}`}
          />
        ))}
      </div>
      <span className="strength-label">{label}</span>
    </div>
  );
}
