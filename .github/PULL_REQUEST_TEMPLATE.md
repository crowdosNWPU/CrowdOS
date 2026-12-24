## Summary

<!-- Briefly describe what this PR changes and why. -->

## Type of Change

- [ ] Bug fix
- [ ] New feature
- [ ] Algorithm / SPI plugin
- [ ] Documentation / Deployment

## Verification Checklist

- [ ] Frontend type-check & build pass (`cd crowdos-web && npx vue-tsc --noEmit && npm run build`)
- [ ] All 8 Maven modules compile and pass JUnit 5 tests (`mvn -B test` under JDK 17)
- [ ] New Java files include the standard CrowdOS Apache-2.0 license header
- [ ] No runtime data, secrets, or local planning files are included in the diff
