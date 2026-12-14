export const REVIEW_AGENTS = [
  {
    id: 'ATS_GATEKEEPER',
    name: 'ATS Gatekeeper',
    focus: 'Structural parseability and JD keyword alignment',
    critical: true,
  },
  {
    id: 'RECRUITER',
    name: 'Recruiter',
    focus: 'First impression, clarity, and resume scannability',
    critical: false,
  },
  {
    id: 'HIRING_MANAGER',
    name: 'Hiring Manager',
    focus: 'Role suitability, experience depth, and achievements',
    critical: true,
  },
  {
    id: 'TECHNICAL_LEAD',
    name: 'Technical Lead',
    focus: 'Technical skills, architecture, and project rigor',
    critical: true,
  },
  {
    id: 'COMPETITIVE_BENCHMARK',
    name: 'Competitive Benchmark',
    focus: 'Role-specific hiring-bar expectations without fabricated profiles',
    critical: false,
  },
  {
    id: 'CEO',
    name: 'CEO Agent',
    focus: 'Business impact, ownership, and leadership signal',
    critical: false,
  },
  {
    id: 'HR',
    name: 'HR Agent',
    focus: 'Communication clarity, credibility, and professionalism',
    critical: false,
  },
];

export const SYNTHESIZER_AGENT = {
  id: 'RESUME_FIXER',
  name: 'Resume Fixer',
  focus: 'Fact-preserving rewrites separated from candidate verification prompts',
};
