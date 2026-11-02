const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');

const modules = ['auth-service', 'inventory-service', 'supplier-service'];
const images = { mysql: '8.0.33', rabbitmq: '3.13.7-management' };

function checkImages(text, compose = false) {
  const pattern = compose ? /image:\s*["']?(mysql|rabbitmq):([^\s"']+)/g
    : /["'](mysql|rabbitmq):([^\s"']+)["']/g;
  const found = [...text.matchAll(pattern)];
  for (const [, image, tag] of found) assert.equal(tag, images[image], `${image} must use ${images[image]}`);
  return found.map(match => match[1]);
}

function checkReport(xml, minimum = 1) {
  const suite = xml.match(/<testsuite\s[^>]*>/);
  assert.ok(suite, 'Missing Surefire testsuite');
  const attributes = Object.fromEntries([...suite[0].matchAll(/([\w]+)="([^"]*)"/g)].map(m => [m[1], m[2]]));
  assert.ok(Number(attributes.tests) >= minimum, 'No required tests executed');
  for (const field of ['failures', 'errors', 'skipped']) assert.equal(Number(attributes[field]), 0, `${field} must be zero`);
  assert.doesNotMatch(xml, /<skipped(?:\s|\/|>)/, 'Skipped test case');
}

function javaFiles(directory) {
  return fs.readdirSync(directory, { withFileTypes: true }).flatMap(entry => {
    const file = path.join(directory, entry.name);
    return entry.isDirectory() ? javaFiles(file) : entry.name.endsWith('.java') ? [file] : [];
  });
}

function run(mode) {
  if (mode === 'versions') {
    const found = [];
    for (const file of fs.readdirSync('.').filter(name => /^docker-compose.*\.yml$/.test(name))) {
      found.push(...checkImages(fs.readFileSync(file, 'utf8'), true));
    }
    assert.ok(found.includes('mysql') && found.includes('rabbitmq'), 'Missing Compose images');
    for (const module of modules) {
      for (const file of javaFiles(`${module}/src/test/java`)) checkImages(fs.readFileSync(file, 'utf8'));
    }
    console.log('Compose and test image versions match the pinned policy.');
  } else if (mode === 'reports') {
    for (const module of modules) {
      const directory = `${module}/target/surefire-reports`;
      const reports = fs.readdirSync(directory).filter(file => /^TEST-.*\.xml$/.test(file));
      assert.ok(reports.length, `${module}: no reports`);
      for (const report of reports) checkReport(fs.readFileSync(path.join(directory, report), 'utf8'));
      const required = javaFiles(`${module}/src/test/java`).filter(file => {
        const text = fs.readFileSync(file, 'utf8');
        return /@Testcontainers\b|DockerClientFactory/.test(text) || /(?:MySqlMigrationTest|AdminBootstrapTransactionTest)\.java$/.test(file);
      });
      assert.ok(required.some(file => file.endsWith('MySqlMigrationTest.java')), 'Missing MySQL migration contract');
      for (const file of required) {
        const text = fs.readFileSync(file, 'utf8');
        const packageName = text.match(/package\s+([\w.]+);/)[1];
        const report = path.join(directory, `TEST-${packageName}.${path.basename(file, '.java')}.xml`);
        assert.ok(fs.existsSync(report), `Missing required container report: ${report}`);
        checkReport(fs.readFileSync(report, 'utf8'), file.endsWith('MySqlMigrationTest.java') ? 4 : 1);
      }
    }
    console.log('All migration/container reports exist; failures, errors and skipped are zero.');
  } else throw new Error('Use versions or reports');
}

module.exports = { checkImages, checkReport };
if (require.main === module) run(process.argv[2]);
