const { test } = require('node:test');
const assert = require('node:assert/strict');
const { checkImages, checkReport } = require('./check-infra.cjs');

test('accepts fixed versions and rejects floating or divergent image tags', () => {
  checkImages('image: mysql:8.0.33\nimage: rabbitmq:3.13.7-management', true);
  checkImages('new MySQLContainer<>("mysql:8.0.33")');
  for (const image of ['mysql:8.0', 'mysql:8.0.34', 'rabbitmq:3-management', 'rabbitmq:3.13-management']) {
    assert.throws(() => checkImages(`image: ${image}`, true));
    assert.throws(() => checkImages(`new Container("${image}")`));
  }
});

test('requires executed tests with no failures, errors or skips', () => {
  const report = '<testsuite tests="3" failures="0" errors="0" skipped="0"><testcase/></testsuite>';
  checkReport(report, 3);
  for (const field of ['failures', 'errors', 'skipped']) {
    assert.throws(() => checkReport(report.replace(`${field}="0"`, `${field}="1"`)));
  }
  assert.throws(() => checkReport(report.replace('tests="3"', 'tests="0"')));
  assert.throws(() => checkReport(report, 4));
  assert.throws(() => checkReport(report.replace('<testcase/>', '<testcase><skipped/></testcase>')));
  assert.throws(() => checkReport(''));
});
